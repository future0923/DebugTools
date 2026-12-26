#!/usr/bin/env python3
"""Test the released agent and embedded bridge against Reactor/Spring Web on a disposable JVM.
Set DEBUGTOOLS_STREAM_CLASSPATH to local dependency jars, or use the versions cached by the sample.
"""
import io
import json
import os
import selectors
import socket
import struct
import subprocess
import tempfile
import time
from pathlib import Path
from zipfile import BadZipFile, ZipFile

ROOT = Path(__file__).resolve().parents[2]
FIXTURE = Path(__file__).with_name("StreamFixture.java")


def classpath():
    if value := os.getenv("DEBUGTOOLS_STREAM_CLASSPATH"):
        return value
    base = Path.home() / ".m2" / "repository"
    jars = [base / (key + "/" + version + "/" + key.split("/")[-1] + "-" + version + ".jar")
            for key, version in [("io/projectreactor/reactor-core", "3.4.2"),
                                 ("org/reactivestreams/reactive-streams", "1.0.3"),
                                 ("org/springframework/spring-web", "5.3.3"),
                                 ("org/springframework/spring-core", "5.3.3"),
                                 ("org/springframework/spring-jcl", "5.3.3"),
                                 ("org/springframework/spring-beans", "5.3.3"),
                                 ("org/springframework/spring-context", "5.3.3"),
                                 ("org/springframework/spring-expression", "5.3.3"),
                                 ("org/springframework/spring-aop", "5.3.3")]]
    if not all(jar.is_file() for jar in jars):
        raise SystemExit("Set DEBUGTOOLS_STREAM_CLASSPATH to local Reactor Core, reactive-streams, Spring Web and Spring Context (including their dependencies).")
    return os.pathsep.join(map(str,jars))


def free_port():
    with socket.socket() as sock:
        sock.bind(("127.0.0.1",0))
        return sock.getsockname()[1]

def embedded_bridge(component):
    # Rust embeds the helper JAR as one data segment. A ZIP end record gives its exact start and end.
    index = component.find(b"PK\x05\x06")
    while index != -1 and index + 22 <= len(component):
        disk, central_disk, _, count, size, offset, comment = struct.unpack_from("<HHHHIIH",component,index+4)
        start = index - size - offset
        if disk == central_disk == 0 and count and start >= 0 and component.startswith(b"PK\x03\x04",start):
            candidate = component[start:index+22+comment]
            try:
                with ZipFile(io.BytesIO(candidate)) as jar:
                    if "cc/debugtools/openidea/Bridge.class" in jar.namelist(): return candidate
            except BadZipFile: pass
        index = component.find(b"PK\x05\x06",index+4)
    raise AssertionError("No embedded DebugTools bridge JAR in packaged component")


def main(temp):
    java = Path(os.environ["JAVA_HOME"]) / "bin/java" if "JAVA_HOME" in os.environ else "java"
    javac = Path(java).with_name("javac")
    package = Path(os.environ.get("DEBUGTOOLS_TEST_PACKAGE", ROOT / "dist/debug-tools-openidea-0.1.0.oiplugin"))
    bridge = temp / "bridge.jar"
    with ZipFile(package) as archive:
        agent = archive.extract("agent/debug-tools-agent.jar", temp)
        bridge.write_bytes(embedded_bridge(archive.read("plugin.wasm")))
    subprocess.run([javac,"-cp",agent,"-d",temp,FIXTURE.with_name("FailedWriteProbe.java")],check=True)
    subprocess.run([java,f"-Duser.home={temp}","-cp",os.pathsep.join([str(temp),str(agent)]),
                    "io.github.future0923.debug.tools.server.netty.handler.FailedWriteProbe"],check=True,timeout=10)
    dependencies = classpath()
    subprocess.run([javac,"-parameters","-cp",dependencies,"-d",temp,FIXTURE],check=True)
    cp = os.pathsep.join([str(temp),dependencies])
    http, tcp = free_port(), free_port()
    while tcp==http: tcp=free_port()
    fields = dict(className="demo.StreamFixture",tcpPort=tcp,httpPort=http)
    marker = temp / "cancelled"

    def run(op, timeout=12, **args):
        data = json.dumps(dict(fields,op=op,**args))
        result = subprocess.run([java,"-jar",bridge],input=data,capture_output=True,text=True,timeout=timeout)
        if result.returncode: raise RuntimeError(result.stderr)
        return [json.loads(line) for line in result.stdout.splitlines()]

    def wait_for(name,timeout=6):
        deadline=time.monotonic()+timeout
        while not (temp/name).is_file() and time.monotonic()<deadline: time.sleep(.03)
        assert (temp/name).is_file(),name

    def disconnect_before_return(method, invocation):
        client = subprocess.Popen([java,"-jar",bridge],stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=subprocess.PIPE,text=True)
        try:
            json.dump(dict(fields,op="invoke",method=method,**invocation),client.stdin)
            client.stdin.close()
            wait_for(method+"-entered")
        finally:
            client.terminate();client.wait(timeout=5)
        # Allow channelInactive to finish its cleanup pass before the target returns its result.
        time.sleep(.25)
        (temp/(method+"-resume")).touch()
        wait_for(method+"-returned")

    flags = f"server=true,tcpPort={tcp},httpPort={http},hotswap=true"
    with (temp / "jvm.log").open("w+") as log:
        app = subprocess.Popen([java,f"-Duser.home={temp}",f"-Dtest.cancellation={marker}",
                                f"-javaagent:{agent}={flags}","-cp",cp,fields["className"]],stdout=log,stderr=log)
        try:
            deadline = time.monotonic()+20
            while time.monotonic()<deadline and app.poll() is None:
                try:
                    target, = run("connect", method="events")
                    if target["classes"]: break
                except RuntimeError: pass
                time.sleep(.15)
            else:
                log.seek(0)
                raise AssertionError(log.read())
            args = dict(types=[],parameters=[],paramText="{}",instance=target["instance"],
                        loader=target["classes"][0]["classLoaderIdentity"],streamEvents=True,streamingReturn=True)
            first, end, footer = run("invoke",method="events",**args)
            assert first["eventType"]=="NEXT" and first["event"]=="delta" and first["eventId"]=="event-1", first
            assert first["retry"]=="275" and first["comment"]=="synthetic sample" and first["sequence"]==1, first
            assert json.loads(first["data"])=={"text":"hello","large":2**63-1}, first
            assert end["eventType"]=="COMPLETE" and end["sequence"]==2 and footer=={"streamComplete":True}
            first, error, footer = run("invoke",method="failure",**args)
            assert first["data"]=="first" and error["eventType"]=="ERROR" and "test stream error" in error["throwable"]
            assert footer=={"streamComplete":True}
            late, end, footer=run("invoke",method="late",timeout=32,**args)
            assert late["data"]=="late first" and end["eventType"]=="COMPLETE", "Lost a stream whose first event arrived after 20 seconds."
            live = subprocess.Popen([java,"-jar",bridge],stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=subprocess.PIPE,text=True)
            try:
                json.dump(dict(fields,op="invoke",method="endless",**args),live.stdin)
                live.stdin.close()
                with selectors.DefaultSelector() as sel:
                    sel.register(live.stdout, selectors.EVENT_READ)
                    assert sel.select(10), "No live NEXT packet"
                    assert json.loads(live.stdout.readline())["data"]=="started"
            finally:
                live.terminate()
                live.wait(timeout=5)
            deadline=time.monotonic()+4
            while not marker.exists() and time.monotonic()<deadline: time.sleep(.04)
            assert marker.read_text()=="cancelled","Agent did not cancel Flux on release of its helper"
            quiet = subprocess.Popen([java,"-jar",bridge],stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=subprocess.PIPE,text=True)
            try:
                json.dump(dict(fields,op="invoke",method="quiet",**args),quiet.stdin)
                quiet.stdin.close()
                deadline=time.monotonic()+8
                while not (temp/"quiet-ready").exists() and time.monotonic()<deadline: time.sleep(.04)
                assert (temp/"quiet-ready").exists(),"Agent did not subscribe to the silent Flux"
            finally:
                quiet.terminate();quiet.wait(timeout=5)
            deadline=time.monotonic()+4
            while not (temp/"quiet-cancelled").exists() and time.monotonic()<deadline: time.sleep(.04)
            assert (temp/"quiet-cancelled").exists(),"Pre-first-event cancellation did not reach the publisher"
            disconnect_before_return("afterReturn",args)
            wait_for("late-cancelled")
            def keys():
                reply,=run("invoke",method="cacheKeys",**args)
                return set(reply["printResult"].splitlines())
            clean = keys()
            trace = dict(traceMethod=True,traceMaxDepth=2,traceSQL=False,traceMyBatis=False,
                         traceSkipStartGetSetCheckBox=False,traceBusinessPackageRegexp="demo.*",traceIgnorePackageRegexp="")
            delivered, = run("invoke",method="retainedObject",traceMethodDTO=trace,**args)
            transferred = clean | {delivered["offsetPath"],delivered["traceOffsetPath"]}
            assert keys()==transferred,"Successful writes lost client-owned roots"
            disconnect_before_return("lateObject",dict(args,traceMethodDTO=trace))
            disconnect_before_return("lateFailure",args)
            time.sleep(.3)
            assert keys()==transferred,"An undelivered exception, result or trace left a root in the Agent"
            run("releaseResult",instance=args["instance"],offsetPath=delivered["offsetPath"],traceOffsetPath=delivered["traceOffsetPath"])
            assert keys()==clean,"Explicit release of the delivered roots failed"
        finally:
            app.terminate()
            try: app.wait(timeout=5)
            except subprocess.TimeoutExpired: app.kill();app.wait()
    print("Real Flux<SSE> metadata, COMPLETE/ERROR, a 21-second first event, cancellation before/after first event and late subscription passed.")
    print("Undelivered object, exception and trace roots were removed; successfully delivered roots remained until explicit release.")


if __name__=="__main__":
    with tempfile.TemporaryDirectory(prefix="openidea-stream-") as directory:
        main(Path(directory))
