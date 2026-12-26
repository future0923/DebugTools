#!/usr/bin/env python3
"""Build an OpenIDEA loopback-only variant of the DebugTools 5.4.1 Agent from upstream source."""
import argparse
import copy
import os
import re
import shutil
import subprocess
import tempfile
from pathlib import Path
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
SERVER = Path("io/github/future0923/debug/tools/server")
SOURCES = ("DebugToolsBootstrap.java", "http/DebugToolsHttpServer.java", "netty/DebugToolsTcpServer.java",
           "netty/handler/ReactiveStreamResultHandler.java", "netty/handler/RunTargetMethodResultWriter.java",
           "netty/handler/RunTargetMethodRequestHandler.java")
MARKER = b"DebugTools-OpenIDEA-Loopback: 1"


def jdk(name):
    home = os.environ.get("JAVA_HOME")
    return str(Path(home) / "bin" / name) if home else name


def rebuild(original, sources, temp, output):
    classes = temp / "classes"
    classes.mkdir()
    for relative in SOURCES:
        dest = temp / relative
        dest.parent.mkdir(parents=True,exist_ok=True)
        shutil.copyfile(sources / "debug-tools-server/src/main/java" / SERVER / relative, dest)

    patch = Path(__file__).resolve().with_suffix(".patch")
    subprocess.run(["patch", "-f", "-F", "0", "-p1", "-i", str(patch)], cwd=temp, check=True)
    # The upstream Maven shade step relocates Netty in the distributed JAR.
    for relative in SOURCES:
        source = temp / relative
        source.write_text(source.read_text().replace("import io.netty.", "import io.github.future0923.debug.tools.dependencies.io.netty."))
    subprocess.run([jdk("javac"), "--release", "8", "-g", "-parameters", "-proc:none", "-Xlint:-options", "-encoding", "UTF-8",
                    "-classpath", str(original), "-d", str(classes), *[str(temp / s) for s in SOURCES]], check=True)
    replacements = {p.relative_to(classes).as_posix(): p.read_bytes() for p in classes.rglob("*.class")}
    with ZipFile(original) as jar, ZipFile(output, "w") as built:
        if b"version=5.4.1" not in jar.read("META-INF/maven/io.github.future0923/debug-tools-attach/pom.properties").splitlines():
            raise ValueError("Expected a DebugTools 5.4.1 agent")
        if set(replacements) != {f"{SERVER.as_posix()}/{name}" for name in (
                "DebugToolsBootstrap.class", "http/DebugToolsHttpServer.class", "netty/DebugToolsTcpServer.class",
                "netty/DebugToolsTcpServer$1.class", "netty/handler/ReactiveStreamResultHandler.class",
                "netty/handler/ReactiveStreamResultHandler$1.class", "netty/handler/ReactiveStreamResultHandler$ActiveStreamSubscription.class",
                "netty/handler/RunTargetMethodResultWriter.class","netty/handler/RunTargetMethodRequestHandler.class")} or not set(replacements).issubset(jar.namelist()):
            raise ValueError("Compiled agent classes differ from the distribution layout")
        if any(re.fullmatch(r"META-INF/[^/]+\.(SF|RSA|DSA|EC)", n, re.I) for n in jar.namelist()):
            raise ValueError("Cannot modify a signed input JAR")
        manifest = jar.read("META-INF/MANIFEST.MF").replace(b"\r\n", b"\n")
        main, _, sections = manifest.partition(b"\n\n")
        main = b"\n".join(line for line in main.splitlines() if not line.lower().startswith(b"debugtools-openidea-loopback:"))
        replacements["META-INF/MANIFEST.MF"] = (main + b"\n" + MARKER + b"\n\n" + sections).replace(b"\n", b"\r\n")
        for entry in jar.infolist():
            payload = replacements.get(entry.filename)
            built.writestr(copy.copy(entry), jar.read(entry) if payload is None else payload)


def verify(agent, temp):
    # Inspect the addresses of the two live listening channels. Probing the machine's other
    # ports could reach a separate process or a system-wide transparent proxy.
    source = temp / "LoopbackProbe.java"
    source.write_text('''import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.*;

public class LoopbackProbe {
    public static void main(String[] args) {
        try { verify(); System.exit(0); }
        catch (Throwable failure) { failure.printStackTrace(); System.exit(1); }
    }

    static void verify() throws Exception {
        String prefix = "cc.debugtools.openidea.agent.";
        int tcp = Integer.parseInt(System.getProperty(prefix + "tcpPort"));
        int http = Integer.parseInt(System.getProperty(prefix + "httpPort"));
        String id = UUID.fromString(System.getProperty(prefix + "instance")).toString();
        if (tcp <= 0 || http <= 0 || tcp == http) throw new AssertionError("Invalid bound ports");
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + http + "/capabilities"))
                .timeout(Duration.ofSeconds(3)).POST(HttpRequest.BodyPublishers.ofString("{}")).build();
        HttpResponse<String> caps = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
        if (caps.statusCode() != 200 || !caps.body().contains(id) ||
            !caps.body().contains(String.valueOf(ProcessHandle.current().pid())))
            throw new AssertionError("Agent identity in /capabilities differs from its startup properties");
        try (Socket socket = new Socket("127.0.0.1", tcp)) {}
        Object bootstrap = Class.forName("io.github.future0923.debug.tools.server.DebugToolsBootstrap")
                .getField("INSTANCE").get(null);
        Object netty = field(field(bootstrap, "tcpServer"), "serverChannel");
        InetSocketAddress tcpAddress = (InetSocketAddress) netty.getClass().getMethod("localAddress").invoke(netty);
        var server = (com.sun.net.httpserver.HttpServer) field(field(bootstrap, "httpServer"), "httpServer");
        InetAddress local = InetAddress.getByName("127.0.0.1");
        if (!new InetSocketAddress(local, tcp).equals(tcpAddress) ||
            !new InetSocketAddress(local, http).equals(server.getAddress()))
            throw new AssertionError("Listener binding: " + tcpAddress + ", " + server.getAddress());
        System.out.println("Live listening addresses " + tcpAddress + ", " + server.getAddress() + ", instance " + id);
    }

    static Object field(Object owner, String name) throws Exception {
        var f = owner.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(owner);
    }
}
''', encoding="utf-8")
    subprocess.run([jdk("java"), f"-Duser.home={temp}", f"-javaagent:{agent}=server=true,tcpPort=0,httpPort=0,hotswap=true",
                    str(source)], cwd=temp, check=True, timeout=40)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source-root", type=Path, default=ROOT.parent, help="DebugTools 5.4.1 source checkout")
    parser.add_argument("--input", type=Path, help="Original DebugTools 5.4.1 Agent (defaults to dist/ under the source root)")
    parser.add_argument("--output", type=Path, default=ROOT / ".build/local-agent/debug-tools-agent.jar")
    parser.add_argument("--verify", action="store_true", help="Start a temporary JVM and test both listeners and the handshake")
    args = parser.parse_args()
    original = (args.input or args.source_root / "dist/debug-tools-agent.jar").resolve()
    output = args.output.resolve()
    if original == output:
        parser.error("The build output needs its own path")
    output.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="local-agent-", dir=output.parent) as directory:
        temp = Path(directory)
        work = temp / "debug-tools-agent.jar"
        rebuild(original, args.source_root.resolve(), temp, work)
        if args.verify:
            verify(work, temp)
        os.replace(work, output)
    print(output)


if __name__ == "__main__":
    main()
