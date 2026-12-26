#!/usr/bin/env python3
"""Exercise the built plugin in the official headless OpenIDEA host and a disposable JVM.

Requires OpenIDEA Server 0.1.56 (OPENIDEA_SERVER or openidea-server on PATH),
Python 3.9+ with blake3, a full JDK 17+, and git. No downloads or IDE settings changes.
"""
import argparse
import base64
import json
import os
import queue
import re
import shutil
import subprocess
import tempfile
import threading
import time
from contextlib import ExitStack, contextmanager
from pathlib import Path
from zipfile import ZipFile

from host_http_check import check_controller_http
from host_result_check import verify_result_lifecycle, write_result_fixture

ROOT = Path(__file__).resolve().parents[1]
PLUGIN = "cc.debugtools.openidea"


def require(condition, message):
    if not condition:
        raise AssertionError(message)


def tool(name):
    jdk = os.environ.get("JAVA_HOME")
    candidate = Path(jdk) / "bin" / name if jdk else None
    value = str(candidate) if candidate and candidate.is_file() else shutil.which(name)
    if not value:
        raise SystemExit(f"Missing {name}. Set JAVA_HOME to a full JDK 17+.")
    return value


@contextmanager
def process(args, log, *, rpc=False, env=None):
    with log.open("wb") as stream:
        child = subprocess.Popen(args, stdin=subprocess.PIPE if rpc else subprocess.DEVNULL,
                                 stdout=subprocess.PIPE if rpc else stream, stderr=stream, env=env)
        try:
            yield child
        finally:
            if child.poll() is None:
                child.terminate()
                try:
                    child.wait(timeout=5)
                except subprocess.TimeoutExpired:
                    child.kill()
                    child.wait()
            if child.stdin:
                child.stdin.close()
            if child.stdout:
                child.stdout.close()


class Host:
    """OpenIDEA's stdio JSON-RPC protocol. View messages are asynchronous notifications."""

    def __init__(self, child):
        self.child = child
        self.ports = {}
        self.inbox = queue.Queue()
        self.events = []
        self.sequence = 0
        self.view_sequence = 0
        threading.Thread(target=self.read, daemon=True).start()

    def read(self):
        try:
            while True:
                length = None
                while True:
                    line = self.child.stdout.readline()
                    if not line:
                        raise EOFError("OpenIDEA server disconnected")
                    if line.strip() == b"":
                        break
                    if line.lower().startswith(b"content-length:"):
                        length = int(line.split(b":", 1)[1])
                if length is None:
                    raise ValueError("Missing Content-Length in OpenIDEA reply")
                self.inbox.put(json.loads(self.child.stdout.read(length)))
        except (OSError, ValueError, EOFError) as exc:
            self.inbox.put(exc)

    def receive(self, deadline):
        remaining = deadline - time.monotonic()
        if remaining <= 0:
            raise TimeoutError("OpenIDEA response timed out")
        try:
            packet = self.inbox.get(timeout=remaining)
        except queue.Empty as exc:
            raise TimeoutError("OpenIDEA response timed out") from exc
        if isinstance(packet, Exception):
            raise packet
        event = packet.get("params", {}).get("event")
        if isinstance(event, dict) and event.get("pluginId") == PLUGIN:
            self.events.append(event)
        return packet

    def request(self, method, params):
        self.sequence += 1
        data = json.dumps({"jsonrpc": "2.0", "id": self.sequence, "method": method,
                           "params": params}, separators=(",", ":"), ensure_ascii=False).encode()
        self.child.stdin.write(f"Content-Length: {len(data)}\r\n\r\n".encode() + data)
        self.child.stdin.flush()
        deadline = time.monotonic() + 60
        while True:
            packet = self.receive(deadline)
            if packet.get("id") == self.sequence:
                if "error" in packet:
                    raise RuntimeError(f"{method}: {packet['error']}")
                return packet.get("result")

    def invoke(self, cmd, **args):
        return self.request("invoke", {"window": "main", "cmd": cmd, "args": args})

    def wait_event(self, start, predicate):
        deadline = time.monotonic() + 15
        while True:
            for event in self.events[start:]:
                if predicate(event):
                    return event
            start = len(self.events)
            self.receive(deadline)

    def view(self, surface, op, **fields):
        self.view_sequence += 1
        sequence = self.view_sequence
        body = dict(op=op, seq=sequence, **self.ports, **fields)
        start = len(self.events)
        self.invoke("plugin_view_event", pluginId=PLUGIN, view=surface, doc=None,
                    event={"kind": "message", "text": json.dumps(body, ensure_ascii=False)})
        result = self.wait_event(start, lambda e: e.get("type") == "viewMessage" and e["view"] == surface
                                 and json.loads(e["message"]).get("seq") == sequence)
        response = json.loads(result["message"])
        if "error" in response:
            raise RuntimeError(f"{surface}.{op}: {response['error']}")
        return response["data"]

    def workbench(self, op, **fields):
        return self.view("workbench", op, **fields)

    def reload(self, op, **fields):
        return self.view("reload-dialog", op, **fields)

    def actions(self, document):
        visual = self.invoke("plugin_language_visuals", doc=document["id"])
        return [item for plugin, item in visual["gutterActions"] if plugin == PLUGIN]

    def command(self, command, path, argument=None):
        caret = {"line": 0, "col": 0}
        editor = {"path": str(path), "language": "java", "selections": [{"start": caret, "end": caret}]}
        self.invoke("plugin_run_command", pluginId=PLUGIN, commandId=command, arg=argument, editor=editor)

    def open_method(self, document, path, method):
        action = next(a for a in self.actions(document) if json.loads(a["argument"])["method"] == method)
        require(action["icon"] == "web/request_full.svg" and action["tooltip"] == "快速调试", action)
        self.command(action["command"], path, action["argument"])
        return self.workbench("init")


def install(host, archive):
    try:
        from blake3 import blake3
    except ImportError as exc:
        raise SystemExit("The host integration test requires Python package blake3. "
                         "Install it in the Python environment used to run this suite.") from exc
    digest = blake3()
    rows = []
    with ZipFile(archive) as bundle:
        manifest = bundle.read("plugin.toml").decode()
        for name in sorted(bundle.namelist()):
            if name.endswith("/") or name == "LICENSE":
                continue
            data = bundle.read(name)
            digest.update(name.encode() + b"\0")
            digest.update(data)
            digest.update(b"\0")
            rows.append({"path": name, "data": base64.b64encode(data).decode()})
    # OpenIDEA derives the optional java.agent grant from contributes.javaAgents.
    grants = ["java.agent"]
    for key in ("required", "optional"):
        declaration = re.search(rf"^{key}\s*=\s*(\[[^\n]*\])", manifest, re.M)
        if declaration:
            grants.extend(json.loads(declaration.group(1)))
    package = {"id": PLUGIN, "digest": digest.hexdigest(), "granted": grants}
    report = host.invoke("plugin_sync_packages", packages=[package], files={PLUGIN: rows})
    require(report["installed"] == [PLUGIN] and not report["failed"], report)
    report = host.invoke("plugin_sync_packages", packages=[package])
    require(not any(report.values()), report)


def create_project(project):
    project.mkdir()
    scripts = project / ".idea/DebugTools/MethodAround"
    scripts.mkdir(parents=True)
    around = json.loads((ROOT / "web/around.js").read_text().split(" = ", 1)[1].rstrip().removesuffix(";"))
    around = around.replace("Object[] methodParameters) {",
                            'Object[] methodParameters) { methodParameters[0] = headers.get("X-Shared") + "/" + headers.get("X-Method") + "/" + headers.get("X-Global");')
    (scripts / "Verify.java").write_text(around, encoding="utf-8")
    write_result_fixture(project)
    greeting = project / "Greeting.java"
    greeting.write_text('''package demo;
public class Greeting {
    public static String hello(String name) { return "before " + name; }
    public static void main(String[] args) throws Exception {
        Class.forName("demo.ResultTabs");
        System.out.println(hello("ready")); Thread.currentThread().join();
    }
}
''', encoding="utf-8")
    api = project / "src/main/java/shop/api/OrderController.java"
    record = project / "src/main/java/shop/model/OrderRequest.java"
    for path in [api, record]:
        path.parent.mkdir(parents=True)
    resources = project / "src/main/resources"
    resources.mkdir(parents=True, exist_ok=True)
    (resources / "application.yml").write_text(
        "server:\n  port: 8090\n  servlet:\n    context-path: /base\nspring:\n  profiles:\n    active: fixture\n", encoding="utf-8")
    (resources / "application-fixture.yaml").write_text(
        "server:\n  port: 8137\n  servlet:\n    context-path: /fixture-api/\n", encoding="utf-8")
    api.write_text('''package shop.api;
import shop.model.OrderRequest;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api")
public class OrderController {
    /** Creates an order.
     * @param request 凭证信息与 {@code 审核状态}
     *                第二行不属于摘要
     */
    @PostMapping(path="/orders/{id}", consumes="application/json")
    public String save(@PathVariable("id") String id, @RequestBody OrderRequest request) {
        return id;
    }
    @RequestMapping(path={"/lookup", "/find"}, method={RequestMethod.GET, RequestMethod.HEAD}, headers="X-Client")
    String /* method location, including its column */
        lookup() {return "";}
    public void inspect(shop.model.SchemaRequest request) {}
    public void expansive(shop.model.WideForm request, shop.model.SmallForm another) {}
}
''', encoding="utf-8")
    record.write_text(r'''package shop.model;
/** Order data.
 * @param sku 凭证\u7f16\u7801
 * @param quantity 份数 &amp; 单位
 */
public record OrderRequest(String sku, int quantity, Voucher voucher) {}
class Voucher extends VoucherBase {
    /** 凭证名称 */ String name;
    /** 上一份凭证 */ Voucher previous;
    external.GeneratedType external;
}
class VoucherBase {
    /** 主键 */ long id;
}
''', encoding="utf-8")
    record.with_name("SchemaRequest.java").write_text('''package shop.model;
import java.util.*;
import java.time.*;
class SchemaRequest extends Envelope<Detail> {
    /** 当前类字段 */ String label;
    LocalDate day;
    LocalDateTime changedAt;
    Status state;
    Rows rows;
    static int ignored;
}
class Envelope<T> {
    T label;
    /** 按键分组 */ Map<String, Set<Item<T>>> batches;
    List<? extends T[]> arrays;
    missing.NotAvailable unresolved;
}
record Item<E>(E value) {}
/** @param quantity 单元数量 */
record Detail(long quantity) {}
class Rows extends ArrayList<Detail> {}
enum Status { /** 已就绪 */ READY, DONE }
''', encoding="utf-8")
    record.with_name("WideForm.java").write_text(
        "package shop.model; class WideForm { WideRows first; /** Tail field */ java.util.List<Long> tail; }\n"
        + "class WideRows { " + "".join(f"int field{i}; " for i in range(520)) + "}\n"
        + "class SmallForm { /** Other parameter */ String label; }", encoding="utf-8")
    before = {"Modified.java": "class Modified { int version=1; }\n", "Removed.java": "class Removed {}\n"}
    after = {"Modified.java": "class Modified { int version=2; }\n", "Added.java": "class Added {}\n"}
    for name, text in before.items():
        (project / name).write_text(text, encoding="utf-8")
    git = ["git", "-C", str(project), "-c", "user.name=Fixture", "-c", "user.email=fixture@example.invalid",
           "-c", "commit.gpgsign=false", "-c", "core.hooksPath=" + os.devnull]
    for args in [["init", "-q"], ["add", "."], ["commit", "-qm", "Fixture baseline"]]:
        subprocess.run(git + args, check=True)
    (project / "Removed.java").unlink()
    for name, text in after.items():
        (project / name).write_text(text, encoding="utf-8")
    return greeting, api, record, before, after


def examples(host, api, record):
    dto = host.invoke("doc_open", path=str(record))
    doc = host.invoke("doc_open", path=str(api))
    generation = "fixture-search"
    index = host.workbench("routeIndex", generation=generation)
    routes = []
    while index["remaining"]:
        index = host.workbench("routeBatch", generation=generation)
        routes.extend(index["routes"])
    require({(r["verb"], r["route"]) for r in routes} >= {
        ("POST", "/api/orders/{id}"), ("GET", "/api/find"), ("HEAD", "/api/lookup")}, routes)
    selected = next(r for r in routes if r["verb"] == "GET" and r["route"] == "/api/find")
    start = len(host.events)
    host.workbench("openRoute", generation=generation, index=selected["index"])
    location = host.wait_event(start, lambda e: e["type"] == "openLocation")
    require(Path(location["path"]).resolve() == api.resolve() and
            api.read_text(encoding="utf-8").splitlines()[location["line"]][location["column"]:].startswith("lookup()"), location)
    host.workbench("openSettings")
    context = host.open_method(doc, api, "save")
    source = context["source"]
    require(source["returnType"] == "String", source)
    templates = source["examples"]
    values = templates["all"]["request"]
    require(list(values) == ["type", "content"] and list(values["content"]) == ["sku", "quantity", "voucher"],
            "Generated JSON lost the parameter envelope or source field order")
    require(values == {"type": "json_entity", "content": {"sku": "", "quantity": 0, "voucher": {
        "name": "", "id": 0, "previous": {}, "external": {}}}}, values)
    require("id" not in templates["current"]["request"]["content"]["voucher"], templates)
    require(templates["simple"]["request"]["content"] == {}, templates)
    require(source["comments"].get("request/content/voucher/name") == "凭证名称", source)
    require(source["comments"].get("request") == "凭证信息与 审核状态", source)
    require(source["comments"].get("request/content/sku") == "凭证编码", source)
    require(source["comments"].get("request/content/quantity") == "份数 & 单位", source)
    schema = source["fieldSchema"]
    require(schema["request"]["type"] == "OrderRequest" and schema["request"]["comment"] == "凭证信息与 审核状态",
            "Parameter type and Javadoc were not propagated")
    require(schema["request/content/voucher"]["fields"] == ["name", "previous", "external", "id"] and
            schema["request/content/voucher/id"]["owner"] == "VoucherBase", "Wrong inherited field order or owner")
    recursive = schema["request/content/voucher/previous"]
    require(recursive.get("refPath") == "request/content/voucher" and recursive["fields"] == schema[recursive["refPath"]]["fields"],
            "A recursive field should retain completion without growing an infinite example")
    route = source["http"]
    require(route.get("port") == 8137 and route.get("contextPath") == "/fixture-api",
            "Active Spring profile did not override the base controller HTTP target")
    check_controller_http(host, context["id"])
    require((route["verb"], route["path"], route["contentType"]) ==
            ("POST", "/api/orders/{id}", "application/json"), route)
    require([(p["param"], p["kind"]) for p in route["bindings"]] == [("id", "path"), ("request", "body")], route)
    require("shop.model.OrderRequest" in host.workbench("completeClass", id=context["id"], prefix="Order"),
            "Class<?> completion should use the declared package and class in the current project")
    old_comment = r"凭证\u7f16\u7801"
    offset = record.read_text(encoding="utf-8").index(old_comment)
    host.invoke("doc_edit", doc=dto["id"], baseVersion=dto["version"],
                changes={"changes": [{"from": offset, "to": offset + len(old_comment), "insert": "product code"}]})
    updated = host.open_method(doc, api, "save")
    require(updated["id"] == context["id"], "Editing documentation changed the method ID")
    require(updated["source"]["comments"].get("request/content/sku") == "product code", updated["source"])
    require(updated["source"]["fieldSchema"]["request/content/sku"]["comment"] == "product code",
            "Field schema kept stale record documentation from disk")
    host.workbench("close", tabId=context["id"])
    context = host.open_method(doc, api, "inspect")
    check_generic_schema(context["source"])
    host.workbench("close", tabId=context["id"])
    context = host.open_method(doc, api, "expansive")
    source = context["source"]
    schema = source["fieldSchema"]
    require(schema["request"]["fields"] == ["first", "tail"] and
            schema["request/content/tail"]["comment"] == "Tail field" and
            schema["request/content/tail"]["type"] == "List<Long>", "An early subtree consumed its sibling's completion")
    require(len(schema["request/content/first"]["fields"]) == 520 and
            schema["request/content/first/field519"]["type"] == "int", "Truncated example dropped a direct field")
    require(schema["another/content/label"]["comment"] == "Other parameter", "Earlier parameter consumed the next schema")
    require(len(source["examples"]["all"]["request"]["content"]["first"]) < 520, "The example expansion limit was lost")
    host.workbench("close", tabId=context["id"])


def check_generic_schema(source):
    schema = source["fieldSchema"]
    content = source["examples"]["all"]["request"]["content"]
    root = "request/content"
    require(schema[root]["fields"] == ["label", "day", "changedAt", "state", "rows", "batches", "arrays", "unresolved"],
            "Instance field order or shadowing disagrees with Java completion")
    require(schema[root+"/label"]["type"] == "String" and schema[root+"/label"]["owner"] == "SchemaRequest",
            "A superclass shadowed the subclass field")
    field = schema[root+"/batches"]
    require((field["type"], field["owner"], field["comment"], field["container"]) ==
            ("Map<String, Set<Item<Detail>>>", "Envelope", "按键分组", "map"), field)
    require(schema[root+"/batches/*/*/value"]["type"] == "Detail" and
            schema[root+"/batches/*/*/value/quantity"]["comment"] == "单元数量", "Lost nested generic bindings")
    require(schema[root+"/arrays"]["type"] == "List<? extends Detail[]>" and
            schema[root+"/arrays/*/*/quantity"]["type"] == "long", "Wildcard or array element lost its type")
    require(schema[root+"/rows"]["container"] == "array" and schema[root+"/rows/*"]["type"] == "Detail",
            "A collection subclass lost its element type")
    require(schema[root+"/unresolved"]["type"] == "NotAvailable" and schema[root+"/unresolved"]["fields"] == [],
            "Unavailable dependencies should preserve their declared type")
    require(schema[root+"/state"]["enumValues"] == ["READY", "DONE"] and
            schema[root+"/state"]["enumComments"].get("READY") == "已就绪", "Missing enum completion or documentation")
    require(content["batches"] == {"": [{"value": {"quantity": 0}}]} and
            content["rows"] == [{"quantity": 0}] and content["arrays"] == [[{"quantity": 0}]],
            "Generated Map, Set or array example disagrees with its element schema")
    require(re.fullmatch(r"\d{4}-\d{2}-\d{2}", content["day"]) and
            re.fullmatch(r"\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}", content["changedAt"]), "Wrong Java date formats")


def run_hello(host, doc, source, pid, **options):
    current = host.open_method(doc, source, "hello")
    target = host.workbench("connect", id=current["id"])
    require(str(target["pid"]) == str(pid), target)
    content = json.dumps({"name": {"type": "simple", "content": "OpenIDEA"}})
    response = host.workbench("invoke", id=current["id"], instance=target["instance"],
                              loader=target["classes"][0]["classLoaderIdentity"],
                              types=["java.lang.String"], paramText=content, **options)
    stdout, stderr = [], []
    deadline = time.monotonic() + 25
    while time.monotonic() < deadline:
        chunk = host.workbench("readInvocation", job=response["job"])
        stdout.append(chunk["stdout"])
        stderr.append(chunk["stderr"])
        if chunk.get("status") is not None:
            require(chunk["status"] == 0, "".join(stderr))
            return current, json.loads("".join(stdout))["printResult"]
        time.sleep(.05)
    raise TimeoutError("Method invocation did not finish")


def request_settings(host, doc, source, pid):
    instance = host.workbench("probe")["instance"]
    def update(scope, name, value):
        host.workbench("updateHeader", instance=instance, scope=scope, name=name, value=value)
    update("global", "X-Global", "global")
    update("global", "X-Shared", "global")
    update("connection", "X-Shared", "connection")
    update("connection", "X-Method", "connection")
    settings = host.workbench("requestSettings", instance=instance)
    require(settings["global"]["headers"]["X-Shared"] == "global" and
            settings["connection"]["headers"]["X-Shared"] == "connection", "Header source information was lost")
    require(host.workbench("requestSettings", instance="other")["connection"] is None,
            "Connection headers escaped their target JVM")
    names = host.workbench("listAroundScripts")
    require("Verify.java" in names, "Original project's MethodAround directory was not scanned")
    script = host.workbench("readAroundScript", name="Verify.java")
    target = host.workbench("setDefaultAround", instance=instance, scope="connection", name="Verify.java")
    require(target["defaultScript"] == "Verify.java", "Default script was not saved for the selected JVM")
    _, response = run_hello(host, doc, source, pid, headers={"X-Method": "method"}, script=script)
    require(response == "before connection/method/global", "The running fixture did not see all three header scopes")
    update("connection", "X-Shared", None)
    _, response = run_hello(host, doc, source, pid, headers={"X-Method": "method"}, script=script)
    require(response == "before global/method/global", "Removing an override did not re-expose the global value")
    for scope,key in [("global","X-Global"),("global","X-Shared"),("connection","X-Method")]:
        update(scope,key,None)
    try:
        host.workbench("readAroundScript", name="../../../Other.java")
    except RuntimeError:
        pass
    else:
        raise AssertionError("Accepted a script path outside the project's MethodAround directory")


def exercise_workbench(host, current, source):
    target_id = current["id"]
    start = len(host.events)
    host.workbench("locate", id=target_id)
    location = host.wait_event(start, lambda e: e["type"] == "openLocation")
    lines = source.read_text(encoding="utf-8").splitlines()
    require(Path(location["path"]).resolve() == source.resolve() and lines[location["line"]][location["column"]:].startswith("hello("),
            location)
    draft = {"paramText": '{"name":{"type":"simple","content":"out"}}', "headers": [["X-From", "workbench", True]]}
    host.workbench("transfer", id=target_id, draft=draft)
    popup = host.view("invoke-dialog", "init")
    require(popup["id"] == target_id and popup["transferredDraft"] == draft, popup)
    draft["paramText"] = '{"name":{"type":"simple","content":"back"}}'
    host.view("invoke-dialog", "transfer", id=target_id, draft=draft)
    docked = host.workbench("init")
    require(docked["id"] == target_id and docked["transferredDraft"] == draft, docked)
    at = int(time.time() * 1000)
    host.workbench("record", id=target_id, summary="成功", at=at)
    first = dict(draft, script="// first", job="first job", trace=True, depth="4", webcontext=True)
    second = dict(first, paramText="{}", script="// second", job="second job")
    host.workbench("record", id=target_id, summary="first", at=at, draft=first)
    host.workbench("record", id=target_id, summary="second", at=at, draft=second)
    host.workbench("save", id=target_id, draft=second)
    host.workbench("close", tabId=target_id)
    require(host.workbench("init").get("empty"), "Last method tab remained open")
    history = host.workbench("history")
    require(len(history) == 3 and len({entry["id"] for entry in history}) == 3, history)
    require(history[2]["at"] == at and history[2]["summary"] == "成功", history)
    original = host.workbench("restore", tabId=history[2]["id"])
    require(original["id"] == target_id and original.get("recordedDraft") is None and original["draft"] == second,
            "Legacy history entries must remain accessible")
    for entry, snapshot in zip(history[:2], [second, first]):
        restored = host.workbench("restore", tabId=entry["id"])
        require(restored["recordedDraft"] == snapshot and restored["draft"] == second,
                "History reused the latest form instead of the selected invocation")
    host.workbench("clearHistory")
    require(host.workbench("history") == [], "History was not cleared")


def redefine(host, doc, source, before, after):
    text = source.read_text(encoding="utf-8")
    offset = text.index("before ")
    host.invoke("doc_edit", doc=doc["id"], baseVersion=doc["version"],
                changes={"changes": [{"from": offset, "to": offset + 7, "insert": "after "}]})
    host.command("reload", source)
    state = host.reload("init")
    target = host.reload("connect", id=state["id"])
    changes = host.reload("changedFiles", id=state["id"], kind="java", withStatus=True)
    require({Path(c["path"]).name: c["status"] for c in changes} ==
            {"Added.java": "A", "Modified.java": "M", "Removed.java": "D"}, changes)
    for change in changes:
        start = len(host.events)
        host.reload("deployDiff", id=state["id"], path=change["path"])
        diff = host.wait_event(start, lambda e: e["type"] == "openDiff")["diff"]
        name = Path(change["path"]).name
        require((diff.get("left"), diff.get("right")) == (before.get(name), after.get(name)), diff)
    response = host.reload("reload", id=state["id"], instance=target["instance"],
                           loader=target["classes"][0]["classLoaderIdentity"], paths=[str(source)], kind="java")
    deadline = time.monotonic() + 30
    while response["state"] in ("QUEUED", "RUNNING"):
        if time.monotonic() >= deadline:
            raise TimeoutError(response["operationId"])
        time.sleep(.15)
        response = host.reload("poll", instance=target["instance"], operationId=response["operationId"])
    require(response["state"] == "SUCCEEDED" and response["result"]["state"] == "REDEFINED", response)
    require(source.read_text(encoding="utf-8") == text, "Reload modified the fixture source on disk")


def fixture_descriptor(host, jvm):
    deadline = time.monotonic() + 20
    while jvm.poll() is None:
        processes = host.workbench("listLocalJvms")["processes"]
        match = next((p for p in processes if str(p["pid"]) == str(jvm.pid)), None)
        if match:
            return match
        if time.monotonic() >= deadline:
            raise TimeoutError(f"Fixture JVM {jvm.pid} did not appear in the host process list")
        time.sleep(.2)
    raise RuntimeError("The fixture JVM exited before discovery")


def verify_jar_descriptor(host, java, classes, temp):
    archive = temp / "Greeting Service.jar"
    with ZipFile(archive, "w") as jar:
        jar.writestr("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\nMain-Class: demo.Greeting\r\n\r\n")
        for file in sorted(classes.rglob("*.class")):
            jar.write(file, file.relative_to(classes))
    args = [java, "-Dfixture.secret=not-for-display", "-jar", str(archive), "--spring.profiles.active=dev",
            "--password", "positional-test-secret"]
    with process(args, temp / "jar-process.log") as jvm:
        item = fixture_descriptor(host, jvm)
        require(item.get("name") == str(archive) and item.get("shortName") == archive.name,
                "Executable JAR entry path or short name lost its spaces")
        require(item.get("fullName") == f"{archive} --spring.profiles.active=dev" and item.get("attachable"),
                "JAR display included private options or lost the public profile")
    eclipse = temp / "org.eclipse.equinox.launcher_fixture.jar"
    archive.rename(eclipse)
    workspace = str(temp / "workspace with spaces")
    with process([java, "-jar", str(eclipse), "-nosplash", "-data", workspace,
                  "--password=not-for-display", "-data", "https://example.invalid/secret",
                  "-data", workspace + " --password=secret"], temp / "eclipse-process.log") as jvm:
        item = fixture_descriptor(host, jvm)
        require(not item["attachable"] and item.get("fullName") == f"{eclipse} -nosplash -data {workspace}",
                "Eclipse launcher details lost a local workspace or exposed unrelated values")
    helper = temp / "bridge-0.1.0.jar"
    eclipse.rename(helper)
    with process([java, "-jar", str(helper)], temp / "other-helper.log") as jvm:
        item = fixture_descriptor(host, jvm)
        require(item.get("shortName") == helper.name and item.get("fullName") == str(helper) and not item["attachable"],
                "Another live bridge should appear read-only")


def verify_compiler_is_hidden(host, java, javac, classes, temp):
    source = temp / "Server.java"
    source.write_text(
        'package ai.openidea.javac; public class Server { '
        'public static void main(String[] args) throws Exception { '
        'System.out.println("READY"); Thread.sleep(30000); } }',
        encoding="utf-8",
    )
    subprocess.run([javac, "-d", str(classes), str(source)], check=True)
    log = temp / "compiler-process.log"
    with process([java, "-cp", str(classes), "ai.openidea.javac.Server"], log) as jvm:
        deadline = time.monotonic() + 10
        while "READY" not in log.read_text():
            require(jvm.poll() is None and time.monotonic() < deadline, "Compiler fixture did not start")
            time.sleep(.1)
        processes = host.workbench("listLocalJvms")["processes"]
        require(all(str(row["pid"]) != str(jvm.pid) for row in processes),
                "OpenIDEA compiler service was offered as an application JVM")


def attach_fixture(host, jvm):
    # Always select the JVM created by this test, even when other JVMs share its name.
    match = fixture_descriptor(host, jvm)
    require(match.get("startTime") and match.get("name") == "demo.Greeting" and match.get("shortName") == "Greeting"
            and match.get("fullName") == "demo.Greeting --server.port=8111" and match.get("attachable"),
            "Unexpected fixture names or visible command-line options")
    identity = {"pid": match["pid"], "startTime": match["startTime"]}
    require(jvm.poll() is None, "Fixture JVM exited before attachment")
    attached = host.workbench("attachLocalJvm", **identity)
    require(attached.get("reused") is False, "Expected to load the agent into a plain JVM")
    ports = {key: attached[key] for key in ("httpPort", "tcpPort")}
    require(len(set(ports.values())) == 2 and all(0 < port < 65536 for port in ports.values()),
            f"Agent failed to select two local ports: {ports}")
    # A newly opened method window gets its connection from project storage, as the UI does.
    saved = host.workbench("init").get("connection")
    require(saved and all(saved.get(k) == v for k, v in ports.items()), "Attach did not save its connection ports")
    host.ports = {k: saved[k] for k in ports}
    applications = host.view("invoke-dialog", "init").get("applications", [])
    require(any(str(t["data"]["pid"]) == str(jvm.pid) and t["httpPort"] == ports["httpPort"] for t in applications),
            "A new method dialog does not list the attached application")
    target = host.workbench("probe")
    require(str(target["pid"]) == str(jvm.pid) and target["instance"] == attached["instance"],
            "Attached JVM differs from the selected fixture")
    # Reopening an existing connection must preserve the original Agent instance.
    require(jvm.poll() is None, "Fixture JVM exited before the second connection")
    again = host.workbench("attachLocalJvm", **identity)
    require(again.get("reused") is True, "Expected to reuse the existing agent")
    require(again["instance"] == attached["instance"], "Second attach replaced the running Agent")
    print(f"PASS  local process selection, live attach, saved ports and reconnect to JVM {jvm.pid}", flush=True)



def verify_connection_lifecycle(host, java, javac, temp):
    # A unique entry ensures restart testing cannot match an application outside this fixture.
    name = "ConnectionFixture_" + temp.name.rsplit("-", 1)[-1].replace("-", "_")
    source = temp / f"{name}.java"
    source.write_text(f'class {name} {{ public static void main(String[] args) throws Exception {{ '
                      'System.out.println("READY"); Thread.sleep(180000); } }')
    subprocess.run([javac, "-d", str(temp), str(source)], check=True)
    args = [java, "-XX:+EnableDynamicAgentLoading", f"-Duser.home={temp}", "-cp", str(temp), name]

    def check_state(identity, expected):
        matches = host.workbench("checkConnections", instances=[identity["instance"]])
        require(len(matches) == 1 and matches[0]["state"] == expected, f"Expected {expected}, got {matches}")

    def descriptor(jvm):
        deadline = time.monotonic() + 12
        while time.monotonic() < deadline and jvm.poll() is None:
            match = next((item for item in host.workbench("listLocalJvms")["processes"]
                          if str(item["pid"]) == str(jvm.pid) and item["name"] == name), None)
            if match:
                return match
            time.sleep(.2)
        raise RuntimeError("Unique connection fixture could not be found")

    host.ports = {}
    with process(args, temp / "connection-original.log") as first:
        item = descriptor(first)
        data = host.workbench("attachLocalJvm", pid=item["pid"], startTime=item["startTime"])
        key = {field: data[field] for field in ("httpPort", "tcpPort", "instance")}
        check_state(key, "connected")
        host.workbench("disconnectTarget", **key)
        require(first.poll() is None, "Disconnect terminated the attached JVM")
        check_state(key, "disconnected")
        require(not host.workbench("init").get("connection"), "Disconnect kept the active binding")
        probe_args = {field: key[field] for field in ("httpPort", "tcpPort")}
        try:
            host.workbench("probe", **probe_args, expectedInstance="different-jvm")
        except RuntimeError as error:
            require("实例已变化" in str(error), str(error))
        else:
            raise RuntimeError("Reconnect ignored the expected agent identity")
        host.workbench("probe", **probe_args, expectedInstance=key["instance"], expectedApplication=data["application"], remark="keep me")
        check_state(key, "connected")
    check_state(key, "stopped")
    apps = host.workbench("init")["applications"]
    require(any(row["data"]["instance"] == key["instance"] for row in apps), "Stopped JVM record vanished")

    with process(args, temp / "connection-restarted.log") as restarted:
        descriptor(restarted)
        rebound = host.workbench("reconnectLocalJvm", **key)
        require(rebound["instance"] != key["instance"] and str(rebound["pid"]) == str(restarted.pid),
                "Reconnect did not attach the restarted JVM")
        require(host.workbench("checkConnections", instances=[key["instance"]]) == [], "Old PID card survived reconnect")
        new_key = {field: rebound[field] for field in ("httpPort", "tcpPort", "instance")}
        check_state(new_key, "connected")
        apps = host.workbench("init")["applications"]
        require(any(t["data"]["instance"] == new_key["instance"] and t["remark"] == "keep me" for t in apps),
                "Reconnect lost the saved remark")
        host.workbench("forgetTargets", **new_key)
        require(restarted.poll() is None, "Deleting the card stopped the application")
        require(host.workbench("checkConnections", instances=[new_key["instance"]]) == [], "Deleted card was retained")
        require(any(t["data"]["jvmEntry"] == "demo.Greeting" for t in host.workbench("init")["applications"]),
                "Deleting one record removed the other application")
    print("PASS  actual JVM exit, preserved stopped/disconnected card, identity check, PID change on restart and individual deletion", flush=True)

def verify(server, package, temp):
    project = temp / "project"
    source, api, record, before, after = create_project(project)
    java, javac = tool("java"), tool("javac")
    env = dict(os.environ, OPENIDEA_SERVER_HOME=str(temp / "host"))
    with ExitStack() as stack:
        child = stack.enter_context(process([server, "--stdio"], temp / "host.log", rpc=True, env=env))
        host = Host(child)
        version = host.request("initialize", {"version": 4})
        print(f"OpenIDEA {version['version']} · {package.name}", flush=True)
        host.invoke("open_project", path=str(project))
        host.invoke("project_trust_set", path=str(project), trusted=True, folder=False)
        install(host, package)
        classes = temp / "classes"
        classes.mkdir()
        subprocess.run([javac, "-parameters", "-d", str(classes), str(source), str(project / "ResultTabs.java")], check=True)
        args = [java, "-XX:+EnableDynamicAgentLoading", f"-Duser.home={temp}", "-cp", str(classes), "demo.Greeting",
                "--server.port=8111", "--api-token=not-for-display"]
        jvm = stack.enter_context(process(args, temp / "agent.log"))
        document = host.invoke("doc_open", path=str(source))
        require(len(host.actions(document)) == 2, "Expected both Java method gutter actions by default")
        for enabled in (False, True):
            host.invoke("settings_set", scope="project", key="plugins", value=json.dumps({PLUGIN: {"lineMarkerVisible": enabled}}))
            require(bool(host.actions(document)) == enabled, f"lineMarkerVisible={enabled} did not apply")
        require(host.workbench("init").get("empty"), "Expected an empty workbench")
        examples(host, api, record)
        print("PASS  installation, gutter settings, cross-file record examples, Javadoc, Spring route search and exact source navigation", flush=True)
        verify_jar_descriptor(host, java, classes, temp)
        verify_compiler_is_hidden(host, java, javac, classes, temp)
        attach_fixture(host, jvm)
        verify_result_lifecycle(host, project, jvm)
        current, first = run_hello(host, document, source, jvm.pid)
        require(first == "before OpenIDEA", first)
        request_settings(host, document, source, jvm.pid)
        exercise_workbench(host, current, source)
        redefine(host, document, source, before, after)
        _, last = run_hello(host, document, source, jvm.pid)
        require(last == "after OpenIDEA", last)
        print(f"PASS  gutter invocation, source location, draft transfer, history, Git A/M/D diffs, "
              f"unsaved hot reload in JVM {jvm.pid}: {first} → {last}", flush=True)
        verify_connection_lifecycle(host, java, javac, temp)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--server", default=os.environ.get("OPENIDEA_SERVER") or shutil.which("openidea-server"))
    parser.add_argument("--package", type=Path, help="Built .oiplugin archive (default: current version under dist)")
    args = parser.parse_args()
    if not args.server or not shutil.which(args.server):
        parser.error("Supply --server, set OPENIDEA_SERVER, or put the official openidea-server executable on PATH")
    version = re.search(r'^version\s*=\s*"([^"]+)"', (ROOT / "plugin.toml").read_text(), re.M).group(1)
    package = args.package or ROOT / "dist" / f"debug-tools-openidea-{version}.oiplugin"
    if not package.is_file():
        parser.error(f"{package} does not exist. Run scripts/build.sh first.")
    with tempfile.TemporaryDirectory(prefix="openidea-debugtools-test-") as td:
        temp = Path(td).resolve()
        try:
            verify(args.server, package, temp)
        except Exception:
            for name in ["host.log", "agent.log"]:
                log = temp / name
                if log.is_file():
                    print(f"\n{name}\n{log.read_text(errors='replace')[-3000:]}", flush=True)
            raise


if __name__ == "__main__":
    main()
