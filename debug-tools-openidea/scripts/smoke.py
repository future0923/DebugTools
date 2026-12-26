#!/usr/bin/env python3
"""Exercise the packaged helper and agent against a disposable JVM."""
import base64
import json
import os
import re
import socket
import subprocess
import tempfile
import time
from pathlib import Path
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
BRIDGE = ROOT / "bridge/target/bridge.jar"
AGENT = ROOT / "dist/agent/debug-tools-agent.jar"
SOURCE = ROOT / "tests/fixture/demo/Greeting.java"
SUFFIX = SOURCE.with_name("Suffix.java")


def free_port():
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        return sock.getsockname()[1]


def verify_artifacts():
    # Check exactly the agent and the helper distributed inside the component.
    package = Path(os.environ.get("DEBUGTOOLS_TEST_PACKAGE", ROOT / "dist/debug-tools-openidea-0.1.0.oiplugin"))
    with ZipFile(package) as archive:
        assert archive.read("agent/debug-tools-agent.jar") == AGENT.read_bytes()
        assert BRIDGE.read_bytes() in archive.read("plugin.wasm")


def jbr_startup_options(java):
    package = Path(os.environ.get("DEBUGTOOLS_TEST_PACKAGE", ROOT / "dist/debug-tools-openidea-0.1.0.oiplugin"))
    with ZipFile(package) as archive:
        section = archive.read("plugin.toml").decode().split("[[contributes.javaAgents]]", 1)[1].split("[[", 1)[0]
    assert 'jdk = "jetbrains"' in section and 'executor = "DebugTools"' in section
    options = re.findall(r'^    "([^"]+)",$', section.split("vmOptions = [", 1)[1], re.M)
    release = Path(java).resolve().parents[1] / "release"
    return options if release.exists() and 'IMPLEMENTOR="JetBrains' in release.read_text() else []


def verify(temp):
    tcp, http = free_port(), free_port()
    while http == tcp:
        http = free_port()
    java = os.environ.get("JAVA_HOME")
    java = str(Path(java) / "bin/java") if java else "java"
    javac = str(Path(java).with_name("javac"))
    classes, dependencies, resources = (temp / name for name in ("classes", "dependencies", "resources"))
    for path in (classes, dependencies, resources):
        path.mkdir()
    subprocess.run([javac, "-parameters", "-d", str(classes), str(SOURCE), str(SUFFIX)], check=True)
    dependency = temp / "Extra.java"
    dependency.write_text('package demo; public class Extra { public static String mark(String s) { return "(" + s + ")"; } }')
    subprocess.run([javac, "-d", str(dependencies), str(dependency)], check=True)
    (classes / "debug-tools-agent.properties").write_text(f"watchResources={resources}\n")

    def call(op, **fields):
        request = dict(op=op, tcpPort=tcp, httpPort=http, **fields)
        result = subprocess.run([java, "-jar", str(BRIDGE)], input=json.dumps(request),
                                text=True, capture_output=True, timeout=30)
        if result.returncode:
            raise RuntimeError(result.stderr.strip())
        return json.loads(result.stdout)

    def await_operation(action, target, **fields):
        operation = call(action, **target, **fields)
        deadline = time.monotonic() + 20
        while operation["state"] in ("QUEUED", "RUNNING"):
            if time.monotonic() > deadline:
                raise TimeoutError(operation["operationId"])
            time.sleep(.1)
            operation = call("poll", operationId=operation["operationId"], instance=target["instance"])
        return operation

    flags = f"server=true,tcpPort={tcp},httpPort={http},hotswap=true"
    options = jbr_startup_options(java)
    if options:
        probe = ROOT / "tests/fixture/HotSwapStartupProbe.java"
        subprocess.run([javac, "-d", str(classes), str(probe)], check=True)
        result = subprocess.run([java, *options, "-Duser.home=" + str(temp),
                                 f"-javaagent:{AGENT}=server=true,tcpPort=0,httpPort=0,hotswap=true",
                                 "-cp", str(classes), "HotSwapStartupProbe"], capture_output=True, text=True, timeout=35)
        assert result.returncode == 0 and "URLClassPath proxy initialized" in result.stdout, result.stdout + result.stderr
        print("Packaged JBR launch options: URLClassPath proxy and enhanced class redefinition passed")
    with (temp / "agent.log").open("w+") as log:
        proc = subprocess.Popen([java, *options, "-Duser.home=" + str(temp), f"-javaagent:{AGENT}={flags}",
                                 "-cp", os.pathsep.join(map(str, (classes, dependencies))), "demo.Greeting"], stdout=log, stderr=subprocess.STDOUT)
        try:
            source = SOURCE.read_text()
            context = call("describe", name=SOURCE.name, source=source, offset=source.index('Suffix.prefix()'), methodMode=True)
            assert context["parameters"] == [{"type": "String", "name": "name"}]
            deadline = time.monotonic() + 20
            while time.monotonic() < deadline and proc.poll() is None:
                try:
                    target = call("connect", **context)
                    if target["classes"]:
                        break
                except RuntimeError:
                    pass
                time.sleep(.2)
            else:
                log.seek(0)
                raise RuntimeError(log.read())
            assert str(target["pid"]) == str(proc.pid)
            loaded = target["classes"][0]
            overloads = [m["parameterTypes"] for m in loaded["methods"] if m["name"] == "hello"]
            assert ["int"] in overloads and ["java.lang.String"] in overloads
            selection = dict(context, instance=target["instance"], loader=loaded["classLoaderIdentity"])

            def named(name, value):
                return json.dumps({name: {"type": "simple", "content": value}})

            def hello(**options):
                return call("invoke", **selection, types=["java.lang.String"],
                            paramText=named("name", "OpenIDEA"), **options)["printResult"]

            def method_at(marker):
                description = call("describe", name=SOURCE.name, source=source,
                                   offset=source.index(marker), methodMode=True)
                return dict(description, instance=target["instance"], loader=loaded["classLoaderIdentity"])

            assert hello() == "before OpenIDEA"
            assert call("recentSql", instance=target["instance"])["records"] == []
            void = call("invoke", **method_at("recordSqlFixture()"), types=[], paramText="{}")
            assert void["resultFlag"] == 1 and void["resultClassType"] == "VOID", void
            recorded = call("recentSql", instance=target["instance"])["records"]
            assert any(item["sql"] == "select 'sql-history-fixture'" and item["consumeTimeMillis"] == 7
                       and item["dbType"] == "fixture-db" for item in recorded), recorded
            try:
                call("recentSql", instance="a-different-JVM")
            except RuntimeError as error:
                assert "目标 JVM 已重启" in str(error), error
            else:
                raise AssertionError("read SQL from a different JVM instance")
            try:
                call("invoke", **selection, types=["java.lang.String"], paramText=named("wrong", "unused"))
            except RuntimeError as error:
                assert "缺少参数 name" in str(error), error
            else:
                raise AssertionError("accepted a missing method argument")

            # Execute the same template, headers, and job parameter as the request editor.
            template_js = (ROOT / "web/around.js").read_text()
            template = json.loads(template_js.split(" = ", 1)[1].rstrip().removesuffix(";"))
            script = template.replace("Object[] methodParameters) {",
                                      'Object[] methodParameters) { methodParameters[0] = headers.get("X-Test") + xxlJobParam;')
            assert hello(headers={"X-Test": "header-"}, xxlJobParam="job", script=script) == "before header-job"

            error = call("invoke", **method_at("fixture exception"), types=[], paramText="{}")
            assert error["resultFlag"] == 0 and "IllegalStateException: fixture exception" in error["throwable"], error

            # The original IDEA JSON page uses the Agent's printable text for all SIMPLE replies.
            expected = {"booleanResult": "false", "boxedResult": "true", "stringResult": "false",
                        "ambiguousResult": "false", "longResult": "9223372036854775807",
                        "nullResult": "Null", "nonFiniteResult": "NaN", "escapedResult": 'quoted "value"\nnext line'}
            records = []
            for name in expected:
                method = next(m for m in loaded["methods"] if m["name"] == name and m["parameterTypes"] == [])
                response = call("invoke", **dict(selection, method=name, parameters=[]), types=[], paramText="{}")
                assert not response.get("throwable") and not response.get("offsetPath"), response
                records.append(dict(response, declaredReturnType=method["returnType"]))
            render = """
                const fs = require('node:fs'), vm = require('node:vm');
                const formatter = vm.runInNewContext(fs.readFileSync('web/result-value.js','utf8') + '\\nscalarResultJson');
                const records = JSON.parse(fs.readFileSync(0, 'utf8'));
                process.stdout.write(JSON.stringify(records.map(formatter)));
            """
            rendered = subprocess.run(["node", "-e", render], cwd=ROOT, input=json.dumps(records),
                                      text=True, capture_output=True, check=True)
            documents = json.loads(rendered.stdout)
            assert len(documents) == len(expected)
            for (name, value), raw in zip(expected.items(), documents):
                actual = json.loads(raw)["result"]
                assert type(actual) is type(value) and actual == value, (name, raw)

            response = call("invoke", **method_at("List.of(List.of"), types=["java.lang.String"],
                            paramText=named("name", "rows"))
            def inspect(view, path):
                return call("inspect", instance=target["instance"], view=view, offsetPath=path)
            assert json.loads(inspect("JSON", response["offsetPath"])["valueText"]) == [["rows", "second"]]
            child = inspect("CHILDREN", response["offsetPath"])["items"][0]
            assert not child["leaf"]
            assert [n["value"] for n in inspect("CHILDREN", child["filedOffset"])["items"]] == ["rows", "second"]

            traced = call("invoke", **selection, types=["java.lang.String"], paramText=named("name", "trace"),
                          traceMethodDTO={"traceMethod": True, "traceMaxDepth": 2, "traceSQL": False,
                                          "traceMyBatis": False, "traceSkipStartGetSetCheckBox": False,
                                          "traceBusinessPackageRegexp": "demo.*", "traceIgnorePackageRegexp": ""})
            assert traced["printResult"] == "before trace", traced
            trace = inspect("TRACE", traced["traceOffsetPath"])["value"]
            assert trace and trace[0]["methodName"] == "hello", trace
            def trace_location(node, text=source):
                return call("traceLocation", className=node["className"], methodName=node["methodName"],
                            methodSignature=node["methodSignature"], files=[{"name":"Greeting.java", "source":text}])["matches"]
            hit, = trace_location(trace[0])
            assert hit["index"] == 0 and source[hit["offset"]:].startswith("hello(String"), hit
            assert trace_location(trace[0], source.replace("hello(String name)", "hello(long name)")) == []

            # Real packet shapes determine the pages; reading a result never releases a sibling tab's object.
            page_tests = [(void, ["ToString", "JSON"]), (error, ["Console", "Debug"]),
                          (response, ["ToString", "JSON", "Debug"]), (traced, ["ToString", "JSON", "Debug", "Trace"])]
            page_tests.extend((r, ["ToString", "JSON"] + ([] if r["resultClassType"] == "NULL" else ["Debug"])) for r in records)
            page_render = render.replace("scalarResultJson", "directResultPages")
            rendered_pages = subprocess.run(["node", "-e", page_render], cwd=ROOT,
                                            input=json.dumps([packet for packet, _ in page_tests]),
                                            text=True, capture_output=True, check=True)
            assert json.loads(rendered_pages.stdout) == [labels for _, labels in page_tests]
            assert inspect("DEBUG", response["offsetPath"])["value"]["name"] == "result"
            assert inspect("DEBUG", error["offsetPath"])["value"]["valueClassName"].endswith("IllegalStateException")
            def release(**values):
                return call("releaseResult", **dict({"instance": target["instance"]}, **values))["results"]
            root, trace_root = response["offsetPath"], traced["traceOffsetPath"]
            for refused in ({"offsetPath": child["filedOffset"]}, {"offsetPath": root, "instance": "stale"}):
                try:
                    release(**refused)
                except RuntimeError as exc:
                    assert "根节点" in str(exc) or "JVM 已重启" in str(exc), exc
                else:
                    raise AssertionError("released an invalid root or targeted a stale JVM")
            assert inspect("DEBUG", root)["value"]["filedOffset"] == root
            receipt = release(offsetPath=root, traceOffsetPath=trace_root)
            assert {r["offsetPath"]: r["removed"] for r in receipt} == {root: True, trace_root: True}
            for path in (root, trace_root, child["filedOffset"]):
                try:
                    inspect("DEBUG", path)
                except RuntimeError as exc:
                    assert "410" in str(exc) and "RESULT_EXPIRED" in str(exc), exc
                else:
                    raise AssertionError("released object still readable: " + path)
            assert release(offsetPath=root, traceOffsetPath=root) == [{"offsetPath":root, "removed":False}]
            assert release() == []
            assert inspect("DEBUG", error["offsetPath"])["value"]["filedOffset"] == error["offsetPath"]
            assert release(offsetPath=error["offsetPath"])[0]["removed"] is True
            print("Direct result pages, original scalar JSON display, lazy roots, exception inspection and targeted/idempotent release passed")

            sources = [{"name": SOURCE.name, "source": source.replace("Suffix.prefix() + name",
                                                                     'Suffix.prefix() + "[" + name + "]"')},
                       {"name": SUFFIX.name, "source": SUFFIX.read_text().replace('"before "', '"after "')}]
            bad = await_operation("reload", selection, sources=[{"name": SOURCE.name, "source": source.replace("Suffix.prefix()", "undefinedName")}])
            assert bad["state"] == "FAILED" and hello() == "before OpenIDEA", bad
            compile_only = await_operation("compile", selection, sources=sources)
            assert compile_only["state"] == "SUCCEEDED" and not compile_only["result"]["deployed"], compile_only
            assert set(compile_only["result"]["compiledClasses"]) == {"demo.Greeting", "demo.Suffix"}
            assert hello() == "before OpenIDEA"
            changed = await_operation("reload", selection, sources=sources)
            assert changed["result"]["state"] == "REDEFINED", changed
            assert set(changed["result"]["classes"]) == {"demo.Greeting", "demo.Suffix"}
            assert hello() == "after [OpenIDEA]"

            # The default class path contains Suffix; Extra lives in another build output.
            local_source = source.replace("Suffix.prefix() + name", "Suffix.prefix() + Extra.mark(name)")
            local = dict(compiler="local", sources=[{"name": SOURCE.name, "source": local_source}])
            class_file = classes / "demo/Greeting.class"
            original_class = class_file.read_bytes()
            try:
                await_operation("compile", selection, **local)
            except RuntimeError as error:
                line = local_source[:local_source.index("Extra.mark")].count("\n") + 1
                assert f"Greeting.java:{line}:" in str(error) and "Extra" in str(error), error
            else:
                raise AssertionError("unavailable dependency was accepted")
            local["classPath"] = str(dependencies)
            checked = await_operation("compile", selection, **local)
            assert checked["result"] == {"compiledClasses": ["demo.Greeting"], "deployed": False}, checked
            assert hello() == "after [OpenIDEA]"
            deployed = await_operation("reload", selection, **local)
            assert deployed["result"]["state"] == "REDEFINED" and hello() == "after (OpenIDEA)", deployed
            assert class_file.read_bytes() == original_class

            resource = b"feature.enabled=true\n"
            name = "config/fixture.properties"
            resource_op = await_operation("reload", selection, resources=[{
                "name": name, "base64": base64.b64encode(resource).decode("ascii")}])
            assert resource_op["result"]["state"] == "FILES_WRITTEN", resource_op
            assert (resources / name).read_bytes() == resource

            wrong = dict(selection, instance="previous-jvm")
            stale = call("invoke", **wrong, types=["java.lang.String"], paramText=named("name", "OpenIDEA"))
            assert "TARGET_INSTANCE_CHANGED" in stale["throwable"], stale
            print(f"PID {proc.pid}: named arguments, exception, script/header/job, JSON, Debug and Trace passed")
            print("Scalar JSON preserved booleans, strings, ambiguous Object, null and a full-precision Java long")
            print("Compile-only and failed builds kept 'before OpenIDEA'; two-class redefine returned 'after [OpenIDEA]'")
            print("Local diagnostics, dependency classpath, local compile/deploy and resource bytes passed")
            print("Stale target was rejected")
        finally:
            proc.terminate()
            try:
                proc.wait(timeout=5)
            except subprocess.TimeoutExpired:
                proc.kill()
                proc.wait()


if __name__ == "__main__":
    verify_artifacts()
    with tempfile.TemporaryDirectory() as directory:
        verify(Path(directory))
