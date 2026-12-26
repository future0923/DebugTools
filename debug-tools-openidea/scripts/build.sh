#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."

source_root="${DEBUG_TOOLS_SOURCE_ROOT:-..}"
agent="${DEBUG_TOOLS_AGENT_JAR:-$source_root/dist/debug-tools-agent.jar}"
if [[ ! -s "$agent" ]]; then
  echo "Missing $agent. Build debug-tools-attach first or set DEBUG_TOOLS_AGENT_JAR." >&2
  exit 1
fi

sdk=.build/openidea
revision=745099feaae47dc8a9d00b15ff046d80871ff1de
if [[ ! -d "$sdk/sdk/rust/openidea-plugin" ]]; then
  mkdir -p .build
  git clone --branch v0.1.56 --depth 1 --filter=blob:none --sparse https://github.com/l0ng-ai/openidea.git "$sdk"
  git -C "$sdk" sparse-checkout set sdk/rust/openidea-plugin
fi
if [[ "$(git -C "$sdk" rev-parse HEAD)" != "$revision" ]]; then
  echo "OpenIDEA SDK checkout must be at $revision" >&2
  exit 1
fi

mkdir -p dist
python3 scripts/build_local_agent.py --input "$agent" --source-root "$source_root" --output .build/local-agent/debug-tools-agent.jar
python3 - <<'AGENT_HASH'
import hashlib
from pathlib import Path
agent = Path(".build/local-agent/debug-tools-agent.jar")
agent.with_name("agent.sha256").write_text(hashlib.sha256(agent.read_bytes()).hexdigest() + "\n")
AGENT_HASH
mvn -q -f bridge/pom.xml package
cargo build --locked --release --target wasm32-wasip2
cp target/wasm32-wasip2/release/debug_tools_openidea.wasm dist/plugin.wasm
python3 - <<'PY'
import os
import shutil
from pathlib import Path
from zipfile import ZipFile, ZIP_DEFLATED

folder = Path("dist")
manifest = Path("plugin.toml").read_text().replace('wasm = "dist/plugin.wasm"', 'wasm = "plugin.wasm"')
(folder / "plugin.toml").write_text(manifest)
files = [Path("LICENSE"), Path("settings.schema.json"), Path("agent/debug-tools-agent.jar"), *sorted(path for path in Path("web").rglob("*") if path.is_file())]
for path in files:
    destination = folder / path
    destination.parent.mkdir(parents=True, exist_ok=True)
    source = Path(".build/local-agent/debug-tools-agent.jar") if path == Path("agent/debug-tools-agent.jar") else path
    shutil.copy2(source, destination)
version = next(line.split('"')[1] for line in manifest.splitlines() if line.startswith("version = "))
output = folder / f"debug-tools-openidea-{version}.oiplugin"
temporary = output.with_suffix(".tmp")
with ZipFile(temporary, "w", compression=ZIP_DEFLATED) as package:
    for path in [Path("plugin.toml"), Path("plugin.wasm"), *files]:
        package.write(folder / path, path)
os.replace(temporary, output)
print(output.resolve())
PY
