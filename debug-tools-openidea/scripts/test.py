#!/usr/bin/env python3
"""Build once and verify the package that OpenIDEA will install."""

import argparse
import hashlib
import os
import re
import shutil
import subprocess
import sys
import tempfile
import time
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]


def environment():
    env = os.environ.copy()
    # A checkout may carry its own tools. Developer machines and CI can also use PATH.
    local = ROOT / ".build/test-tools"
    env["PATH"] = os.pathsep.join([env.get("PATH", ""), str(local / "bin")])
    if (local / "rust/bin/rustc").is_file() and not shutil.which("rustc", path=env["PATH"]):
        env.setdefault("RUSTC", str(local / "rust/bin/rustc"))
    for key, name in [("CARGO_HOME", "cargo"), ("JAVA_HOME", "jdk")]:
        if (local / name).is_dir():
            env.setdefault(key, str(local / name))
    if (local / "python").is_dir():
        env["PYTHONPATH"] = os.pathsep.join(filter(None, [env.get("PYTHONPATH"), str(local / "python")]))
    return env


def run(args, env):
    result = subprocess.run(args, env=env, cwd=ROOT, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                            text=True, errors="replace")
    if result.returncode:
        raise RuntimeError(result.stdout.strip() or f"{args[0]} exited {result.returncode}")
    return result.stdout.strip()


def verify_package(package, workspace):
    with ZipFile(package) as archive:
        expected = {"plugin.toml", "plugin.wasm", "LICENSE", "agent/debug-tools-agent.jar", "settings.schema.json"}
        expected.update(p.relative_to(ROOT).as_posix() for p in (ROOT / "web").rglob("*") if p.is_file())
        names = archive.namelist()
        if len(names) != len(set(names)) or set(names) != expected:
            raise ValueError(f"安装包文件列表不匹配 ∆ {sorted(expected.symmetric_difference(names))}")
        for name in names:
            data = archive.read(name)
            if data != (ROOT / "dist" / name).read_bytes():
                raise ValueError(f"目录安装包与归档不一致 {name}")
            if name.startswith("web/"):
                if data != (ROOT / name).read_bytes():
                    raise ValueError(f"安装包与界面源码不一致 {name}")
                archive.extract(name, workspace)

        refs = {}
        for line in (ROOT / "tests/svg-origins.tsv").read_text().splitlines():
            if line.startswith("#"):
                continue
            name, original, digest = line.split("\t")
            if hashlib.sha256(archive.read(name)).hexdigest() != digest:
                raise ValueError(f"{name} 与原版 {original} 不一致")
            refs[name] = original
        if set(refs) != {n for n in names if n.endswith(".svg")}:
            raise ValueError("安装包中的 SVG 与原版图标清单不匹配")
    return f"{len(names)} 个文件，{len(refs)} 个原版 SVG"


def check(name, action):
    start = time.monotonic()
    try:
        detail = action()
        ok = True
    except Exception as error:
        detail, ok = str(error), False
    return name, ok, time.monotonic() - start, detail


def report(result):
    name, ok, duration, detail = result
    print(f"[{'PASS' if ok else 'FAIL'}] {name} ({duration:.1f}s)", flush=True)
    if detail:
        print(detail, flush=True)
    return ok


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--skip-build", action="store_true", help="verify the existing dist package byte-for-byte")
    args = parser.parse_args()
    env = environment()
    print("验收 dist 中的 DebugTools 安装包" if args.skip_build else "构建并验收 DebugTools for OpenIDEA", flush=True)
    if not args.skip_build and not report(check("构建插件", lambda: run(["bash", "scripts/build.sh"], env))):
        return 1

    version = re.search(r'^version = "(.*?)"$', (ROOT / "plugin.toml").read_text(), re.MULTILINE).group(1)
    built = ROOT / "dist" / f"debug-tools-openidea-{version}.oiplugin"
    with tempfile.TemporaryDirectory(prefix="debugtools-test-") as directory:
        workspace = Path(directory)
        package = workspace / built.name
        shutil.copyfile(built, package)
        digest = hashlib.sha256(package.read_bytes()).hexdigest()
        print(f"{built.name}  SHA-256 {digest}", flush=True)
        if not report(check("安装包和原版 SVG", lambda: verify_package(package, workspace))):
            return 1
        env["DEBUGTOOLS_TEST_WEB_ROOT"] = str(workspace / "web")
        env["DEBUGTOOLS_TEST_PACKAGE"] = str(package)
        commands = [
            ("Rust 行标、选择与 Git 差异", ["cargo", "test", "--lib", "--locked"]),
            ("浏览器界面与点击", ["node", "tests/web/test.mjs"]),
            ("真实 JVM 调用和热重载", [sys.executable, "scripts/smoke.py"]),
            ("真实 Reactor SSE、终态与订阅释放", [sys.executable, "tests/stream/test.py"]),
            ("OpenIDEA 官方宿主集成", [sys.executable, "scripts/test_host.py", "--package", str(package)]),
        ]
        # Each integration test starts a Java agent. Run them serially to avoid ephemeral port races.
        results = []
        with ThreadPoolExecutor(max_workers=2) as workers:
            jobs = [workers.submit(check, title, lambda cmd=cmd: run(cmd, env)) for title, cmd in commands[:2]]
            for job in jobs:
                results.append(report(job.result()))
        for title, cmd in commands[2:]:
            results.append(report(check(title, lambda: run(cmd, env))))
        if hashlib.sha256(built.read_bytes()).hexdigest() != digest:
            print("[FAIL] 验收期间发布包被替换", file=sys.stderr)
            return 1
        prior = 1 if args.skip_build else 2
        print(f"共 {len(results) + prior} 组，通过 {sum(results) + prior} 组", flush=True)
        return 0 if all(results) else 1


if __name__ == "__main__":
    sys.exit(main())
