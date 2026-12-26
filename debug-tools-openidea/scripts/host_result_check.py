"""Check result ownership through the official host, using only this suite's disposable JVM."""
import http.client
import json
import socket
import struct
import time


def write_result_fixture(project):
    source = project / "ResultTabs.java"
    source.write_text('''package demo;
import java.nio.file.*;
import java.util.List;

public class ResultTabs {
    public static List<String> first(String value) throws Exception {
        if (value.equals("unpolled")) {
            Class<?> context = Class.forName("io.github.future0923.debug.tools.base.trace.InvocationContext");
            String id = (String) context.getMethod("currentId").invoke(null);
            Files.writeString(Path.of(System.getProperty("user.home"), "unpolled-invocation"), id);
        }
        return List.of(value);
    }

    public static List<String> second(String value) { return List.of(value); }
}
''', encoding="utf-8")
    return source


def observed_response(tcp_port, correlation):
    # The Agent's supported recovery packet returns the completed response by ID, without invoking the method.
    deadline = time.monotonic() + 8
    while time.monotonic() < deadline:
        if correlation.exists() and correlation.read_text().strip():
            identity = correlation.read_text().strip()
            request = json.dumps({"identity": identity}).encode()
            with socket.create_connection(("127.0.0.1", tcp_port), timeout=.6) as sock:
                sock.sendall(struct.pack(">IBBBBI", 20240508, 0, 1, 17, 1, len(request)) + request)
                with sock.makefile("rb") as response:
                    try:
                        header = response.read(12)
                        if len(header) == 12:
                            magic, _, serializer, cmd, flag, length = struct.unpack(">IBBBBI", header)
                            assert (magic, serializer, cmd, flag) == (20240508, 1, 4, 1)
                            assert 0 < length <= 8 * 1024 * 1024
                            packet = json.loads(response.read(length))
                            assert packet["identity"] == identity and packet["resultClassType"] == "OBJECT"
                            return packet
                    except socket.timeout:
                        pass  # The first request may reach the Agent before it records the response.
        time.sleep(.05)
    raise TimeoutError("The disposable JVM did not record its unpolled result")


def verify_result_lifecycle(host, project, jvm):
    source = project / "ResultTabs.java"
    doc = host.invoke("doc_open", path=str(source))
    first = host.open_method(doc, source, "first")["id"]
    target = host.workbench("connect", id=first)
    assert str(target["pid"]) == str(jvm.pid)
    instance = target["instance"]
    loader = next(c["classLoaderIdentity"] for c in target["classes"] if c["className"] == "demo.ResultTabs")
    http_port, tcp = host.ports["httpPort"], host.ports["tcpPort"]

    def start(tab, label, trace=False):
        params = {"value": {"type": "simple", "content": label}}
        fields = {"types": ["java.lang.String"], "paramText": json.dumps(params)}
        if trace:
            fields["traceMethodDTO"] = {"traceMethod": True, "traceMaxDepth": 1, "traceBusinessPackageRegexp": "demo.*"}
        return host.workbench("invoke", id=tab, instance=instance, loader=loader, **fields)["job"]

    def complete(tab, label, trace=False):
        job = start(tab, label, trace)
        stdout, stderr = [], []
        end = time.monotonic() + 15
        while time.monotonic() < end:
            chunk = host.workbench("readInvocation", job=job)
            stdout.append(chunk["stdout"])
            stderr.append(chunk["stderr"])
            if chunk.get("status") is not None:
                assert chunk["status"] == 0, "".join(stderr)
                packet = json.loads("".join(stdout))
                assert packet["resultFlag"] == 1 and packet["resultClassType"] == "OBJECT", packet
                return packet
            time.sleep(.05)
        raise TimeoutError("The host did not receive its result")

    def check_root(path, present):
        # Independent HTTP observer: checking through the UI's page cache would hide accidental early release.
        conn = http.client.HTTPConnection("127.0.0.1", http_port, timeout=3)
        try:
            conn.request("POST", "/result/inspect", json.dumps({"offsetPath":path, "view":"DEBUG"}),
                         {"Content-Type":"application/json"})
            response = conn.getresponse()
            payload = json.loads(response.read())
            if present:
                assert response.status == 200 and payload["value"]["filedOffset"] == path, payload
            else:
                assert response.status == 410 and payload["code"] == "RESULT_EXPIRED", payload
        finally:
            conn.close()

    initial = complete(first, "original", trace=True)
    root, trace_root = initial["offsetPath"], initial["traceOffsetPath"]
    snap = host.workbench("inspect", id=first, instance=instance, offsetPath=root, view="JSON")
    viewed = {"ToString": initial["printResult"], "JSON": snap["valueText"]}
    draft = {"paramText": '{"value":{"type":"simple","content":"original"}}'}
    record = host.workbench("record", id=first, draft=draft, at=int(time.time()*1000), summary="snapshot")["recordId"]
    for kind, text in viewed.items():
        host.workbench("recordViewed", id=first, recordId=record, kind=kind, text=text)

    second = host.open_method(doc, source, "second")["id"]
    sibling = complete(second, "sibling")["offsetPath"]
    for path in (root, trace_root, sibling):
        check_root(path, True)
    host.workbench("activate", tabId=first)
    new = complete(first, "replacement")["offsetPath"]
    for path in (root, trace_root):
        check_root(path, False)
    for path in (sibling, new):
        check_root(path, True)
    host.workbench("activate", tabId=second)
    host.workbench("close", tabId=first)
    check_root(new, False)
    check_root(sibling, True)

    host.open_method(doc, source, "first")
    job = start(first, "unpolled")
    unread = observed_response(tcp, project.parent / "unpolled-invocation")["offsetPath"]
    # No readInvocation for this job. Verify the exact completed root while its stdout belongs to the host.
    observed = host.workbench("inspect", id=first, instance=instance, offsetPath=unread, view="JSON")
    assert json.loads(observed["valueText"]) == ["unpolled"]
    host.workbench("close", tabId=first)
    check_root(unread, False)
    check_root(sibling, True)
    try:
        host.workbench("readInvocation", job=job)
    except RuntimeError:
        pass
    else:
        raise AssertionError("The closed tab still had a readable job")

    restored = host.workbench("restore", tabId=record)
    assert restored["viewed"] == viewed and restored["recordedDraft"] == draft
    host.workbench("clearHistory")
    assert host.workbench("history") == []
    try:
        host.workbench("restore", tabId=record)
    except RuntimeError:
        pass
    else:
        raise AssertionError("A cleared history snapshot remained accessible")
    host.workbench("close", tabId=first)
    host.workbench("close", tabId=second)
    check_root(sibling, False)
    print("PASS  host result ownership: rerun, background close and buffered unread completion released "
          "exact roots; sibling retained; history snapshots restored and cleared", flush=True)
