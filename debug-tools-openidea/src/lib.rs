mod gutter;
mod jobs;
mod spring_config;
mod trace_location;
mod url_search;
mod request_config;

use openidea_plugin::host;
use openidea_plugin::views::{Body, View, ViewEvent, Viewport, Views};
use openidea_plugin::{register_plugin, Error, Invocation, Plugin, Position, Range};
use serde_json::{json, Value};
use std::collections::{HashMap, HashSet};
use std::hash::{DefaultHasher, Hash, Hasher};

#[derive(Clone)]
enum Revision {
    Editor(u64),
    Content(u64),
    Deleted,
}

fn content_hash(text: &[u8]) -> u64 {
    let mut hash = DefaultHasher::new();
    text.hash(&mut hash);
    hash.finish()
}

fn compile_and_reload(java_source: Option<&str>) -> Result<Option<String>, Error> {
    let (action, argument) = if host::setting_bool("hotSwapCurrentFile") == Some(true) {
        let path = java_source.filter(|path| path.ends_with(".java"))
            .ok_or_else(|| Error::Invalid("请打开要热重载的 Java 源文件".into()))?;
        ("build.compileFile", Some(path))
    } else {
        ("debug.reloadChangedClasses", None)
    };
    let _task = host::begin_task("Compile and Reload Modified Files", false);
    host::execute_command(action, argument).map_err(|error| match error {
        Error::Denied(capability) if capability == "ide.commands" => {
            Error::Denied("请在 Settings → Plugins → DebugTools 中允许 ide.commands".into())
        }
        error => error,
    })
}

fn project_source(project: &host::Project, path: &str) -> Result<String, Error> {
    project.document(path).map(|d| d.text).or_else(|_| project.read_file(path))
}

fn resource_name(path: &str) -> Option<&str> {
    let (_, name) = path.rsplit_once("/src/main/resources/")?;
    (!name.is_empty() && !name.ends_with(".java") && !name.ends_with(".class")).then_some(name)
}

fn matches_kind(path: &str, resource: bool) -> bool {
    if resource { resource_name(path).is_some() } else { path.ends_with(".java") }
}

fn file_revision(project: &host::Project, path: &str) -> Result<Revision, Error> {
    if let Ok(doc) = project.document(path) { return Ok(Revision::Editor(doc.version)); }
    Ok(Revision::Content(content_hash(&project.read_bytes(path)?)))
}

fn selected_bytes(project: &host::Project, path: &str, version: &Revision) -> Result<Vec<u8>, Error> {
    let stale = || Error::Invalid(format!("文件已更新，请重新打开热重载窗口：{path}"));
    match version {
        Revision::Deleted => Err(Error::Invalid(format!("已删除的文件无法部署：{path}"))),
        Revision::Editor(v) => {
            let doc = project.document(path)?;
            if doc.version != *v { return Err(stale()); }
            Ok(doc.text.into_bytes())
        }
        Revision::Content(hash) => {
            let bytes = match project.document(path) {
                Ok(doc) => doc.text.into_bytes(),
                Err(_) => project.read_bytes(path)?,
            };
            if content_hash(&bytes) != *hash { return Err(stale()); }
            Ok(bytes)
        }
    }
}

fn git(project: &host::Project, args: &[&str]) -> Result<openidea_plugin::ProcessOutput, Error> {
    let args: Vec<String> = args.iter().map(|arg| (*arg).into()).collect();
    project.run_process("git", &args, None)
}

fn git_text(project: &host::Project, args: &[&str]) -> Result<String, Error> {
    let out = git(project, args)?;
    if out.status != Some(0) { return Err(Error::Failed(out.stderr.trim().into())); }
    Ok(out.stdout)
}

fn git_changes(project: &host::Project, resource: bool) -> Result<Vec<(String, &'static str)>, Error> {
    let root = git_text(project, &["rev-parse", "--show-toplevel"])?;
    let root = root.trim_end_matches(['\r','\n']);
    let porcelain = git_text(project, &["--no-optional-locks", "-c", "core.fsmonitor=false", "status",
        "--porcelain=v1", "--untracked-files=all", "--ignore-submodules=all", "--no-renames", "-z", "--", "."])?;
    let mut changes = std::collections::BTreeMap::new();
    for entry in porcelain.split('\0') {
        let Some((flags, relative)) = entry.split_at_checked(3) else { continue };
        let path = format!("{root}/{relative}");
        // Added to the index and then removed from disk: neither HEAD nor the working tree has a file.
        if flags == "AD " || !matches_kind(&path, resource) { continue; }
        let status = if flags.contains('D') { "D" } else if flags.contains(['A', '?']) { "A" } else { "M" };
        // A staged deletion followed by an untracked replacement is a modification against HEAD.
        changes.entry(path).and_modify(|old| { if *old != status { *old = "M"; } }).or_insert(status);
    }
    Ok(changes.into_iter().collect())
}

fn show_deploy_diff(project: &host::Project, path: &str, revision: &Revision) -> Result<(), Error> {
    let root = git_text(project, &["rev-parse", "--show-toplevel"])?;
    let relative = std::path::Path::new(path).strip_prefix(root.trim_end_matches(['\r','\n']))
        .ok().and_then(|p| p.to_str()).ok_or_else(|| Error::Invalid("文件不在当前 Git 仓库中".into()))?;
    let head = git(project, &["rev-parse", "--verify", "--quiet", "HEAD"])?;
    let left = match head.status {
        Some(1) => None, // An unborn branch has no previous version.
        Some(0) => {
            let pathspec = format!(":(top,literal){relative}");
            let entry = git_text(project, &["ls-tree", "--full-tree", "-z", "HEAD", "--", &pathspec])?;
            if entry.is_empty() {
                None
            } else {
                let object = format!("HEAD:{relative}");
                let size = git_text(project, &["cat-file", "-s", &object])?;
                let size: usize = size.trim().parse().map_err(|_| Error::Invalid("无法读取变更前的文件大小".into()))?;
                if size > 8 * 1024 * 1024 { return Err(Error::Invalid("文件超过差异预览的 8 MiB 限制".into())); }
                let text = git_text(project, &["cat-file", "blob", &object])?;
                if text.contains('\0') || text.len() != size {
                    return Err(Error::Invalid("无法预览二进制或截断的文件".into()));
                }
                Some(text)
            }
        }
        _ => return Err(Error::Failed(head.stderr)),
    };
    let right = if matches!(revision, Revision::Deleted) { None } else {
        let text = match project.document(path) {
            Ok(doc) => doc.text,
            Err(_) => String::from_utf8(project.read_bytes(path)?)
                .map_err(|_| Error::Invalid("无法预览二进制文件".into()))?,
        };
        if text.contains('\0') { return Err(Error::Invalid("无法预览二进制文件".into())); }
        Some(text)
    };
    let name = path.rsplit('/').next().unwrap_or(path);
    host::open_file_diff(&openidea_plugin::FileDiff {
        left, right, left_label: Some("变更前".into()), right_label: Some("当前版本".into()),
        title: Some(format!("{name} 变更")),
    }, Some(name))
}

fn base64(bytes: &[u8]) -> String {
    const ALPHABET: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    let mut encoded = String::with_capacity(bytes.len().div_ceil(3) * 4);
    for chunk in bytes.chunks(3) {
        let bits = (u32::from(chunk[0]) << 16) | (u32::from(*chunk.get(1).unwrap_or(&0)) << 8)
            | u32::from(*chunk.get(2).unwrap_or(&0));
        for i in 0..4 {
            encoded.push(if i <= chunk.len() { ALPHABET[((bits >> (18 - i*6)) & 63) as usize] as char } else { '=' });
        }
    }
    encoded
}

const BRIDGE: &[u8] = include_bytes!("../bridge/target/bridge.jar");

#[derive(Clone)]
struct Selection {
    files: Vec<(String,Revision)>,
    id: String,
    path: String,
    description: Value,
    offset: usize,
}

#[derive(Default)]
struct DebugTools {
    // A dialog belongs to the project window that opened it.
    selections: HashMap<(String, String), Selection>,
    bridge_path: Option<String>,
    trace_locations: HashMap<(String,String), trace_location::Location>,
    route_indexes: HashMap<String, url_search::Index>,
    allow_java_agent: bool,
    jobs: HashMap<jobs::ViewKey, jobs::InvokeJob>,
    http_jobs: HashMap<jobs::ViewKey, jobs::HttpJob>,
    results: HashMap<jobs::ResultKey, Vec<Value>>,
    next_job: u64,
    tab_order: HashMap<String, Vec<String>>,
    transferred_drafts: HashMap<(String,String),Value>,
    // Shared by the workbench and its detached dialogs, including stopped targets.
    applications: HashMap<String, Vec<Value>>,
}

fn storage_key(prefix: &str, project: &str, method: &str) -> String {
    let mut digest = DefaultHasher::new();
    (project, method).hash(&mut digest);
    format!("{prefix}.{:016x}", digest.finish())
}

fn remove_record_drafts(project: &str, entries: &[Value]) -> Result<(), Error> {
    for entry in entries {
        if let Some(id) = entry["id"].as_str() {
            if entry["hasDraft"] == true { host::storage::delete(&storage_key("record-draft", project, id))?; }
            host::storage::delete(&storage_key("record-viewed", project, id))?;
        }
    }
    Ok(())
}

// Keep persisted drafts and history keyed by the original signature even when docs or examples change.
fn signature(description: &Value) -> Value {
    let Some(method) = description.get("method") else {
        return json!({"className": description["className"]});
    };
    let parameters: Vec<_> = description["parameters"].as_array().into_iter().flatten()
        .map(|p| json!({"name":p["name"], "type":p["type"]})).collect();
    json!({"className":description["className"], "method":method, "parameters":parameters})
}

impl DebugTools {
    fn add_method_tab(&mut self, root: &str, selection: &Selection) {
        let order = self.tab_order.entry(root.to_owned()).or_default();
        if !order.contains(&selection.id) { order.push(selection.id.clone()); }
        self.selections.insert((root.to_owned(), format!("method:{}", selection.id)), selection.clone());
    }

    fn persist_applications(&self, root: &str) -> Result<(), Error> {
        let key = storage_key("applications", root, "");
        host::storage::set(&key, &json!(self.applications.get(root)).to_string())
    }

    fn remember_application(&mut self, root: &str, ports: &Value, result: &Value, remark: Option<&str>) -> Result<(), Error> {
        let targets = self.applications.entry(root.to_owned()).or_default();
        let existing = targets.iter().position(|t| t["httpPort"] == ports["httpPort"] && t["tcpPort"] == ports["tcpPort"]);
        let remark = remark.or_else(|| existing.and_then(|i| {
            let t = &targets[i];
            (t["data"]["application"] == result["application"]).then(|| t["remark"].as_str()).flatten()
        }));
        let prior = existing.map(|index| &targets[index]["data"]).filter(|old| old["instance"] == result["instance"]);
        let mut data = json!({"instance":result["instance"],"pid":result["pid"],"application":result["application"]});
        for field in ["startTime", "jvmEntry"] {
            if let Some(value) = result.get(field).or_else(|| prior.and_then(|old| old.get(field))) { data[field] = value.clone(); }
        }
        let target = json!({"httpPort":ports["httpPort"], "tcpPort":ports["tcpPort"], "remark":remark,"data":data});
        if let Some(i) = existing { targets[i] = target; } else { targets.push(target); }
        self.persist_applications(root)
    }

    fn bridge_args(&mut self) -> Result<[String; 3], Error> {
        if self.bridge_path.is_none() {
            let path = format!("{}/bridge-{}.jar", host::fs::plugin_dir()?, env!("CARGO_PKG_VERSION"));
            // Only run the bytes built into this component, from the private plugin directory.
            host::fs::write_bytes(&path, BRIDGE)?;
            self.bridge_path = Some(path);
        }
        Ok(["-Dfile.encoding=UTF-8".into(), "-jar".into(), self.bridge_path.clone().unwrap()])
    }

    fn bridge(&mut self, ctx: &Invocation, input: Value) -> Result<Value, Error> {
        let args = self.bridge_args()?;
        let project = ctx.project().ok_or_else(|| Error::Invalid("请先打开项目".into()))?;
        let _task = (input["op"] != "checkConnections").then(|| host::begin_task("DebugTools", false));
        let out = project.run_process("java", &args, Some(&input.to_string()))?;
        if out.status != Some(0) {
            return Err(Error::Failed(out.stderr.trim().to_owned()));
        }
        serde_json::from_str(&out.stdout).map_err(|e| Error::Failed(format!("无法读取 Java 助手的响应：{e}")))
    }

    fn packaged_agent_path() -> Result<String, Error> {
        // OpenIDEA 1.19 supplies the private data path but has no package-path getter.
        // Installed packages and headless installs use <plugins>/<id>/<version>.
        let private = host::fs::plugin_dir()?.replace('\\', "/");
        let id = "cc.debugtools.openidea";
        let suffix = format!("/.data/{id}/files");
        let plugins = private.strip_suffix(&suffix)
            .ok_or_else(|| Error::NotFound("找不到已安装的 DebugTools Agent".into()))?;
        let path = format!("{plugins}/{id}/{}/agent/debug-tools-agent.jar", env!("CARGO_PKG_VERSION"));
        host::fs::stat(&path)?;
        Ok(path)
    }

    fn describe(&mut self, ctx: &Invocation, path: &str, source: String, offset: usize, method: bool) -> Result<Value, Error> {
        let mut request = json!({"op":"describe", "name":path.rsplit('/').next(),
            "source":source, "offset":offset, "methodMode":method, "dependencies":[]});
        let mut description = self.bridge(ctx, request.clone())?;
        let project = ctx.project().ok_or(Error::Stale)?;
        let mut tried = HashSet::new();
        let mut paths = HashSet::from([path.to_owned()]);
        let mut total = 0;
        // Resolve just the DTOs referenced by this signature. Keep partial examples for unavailable source.
        for _ in 0..4 {
            let mut added = false;
            for name in description["missingTypes"].as_array().into_iter().flatten().filter_map(Value::as_str) {
                if tried.len() >= 32 || !name.chars().all(|c| c.is_alphanumeric() || c == '_' || c == '$')
                    || name.is_empty() || name.len() > 200 || !tried.insert(name.to_owned()) { continue; }
                let glob = format!("**/{name}.java");
                for candidate in project.find_files(&glob, 8).unwrap_or_default() {
                    if paths.len() >= 49 || !paths.insert(candidate.clone()) { continue; }
                    let text = match project.document(&candidate) {
                        Ok(doc) => doc.text,
                        Err(_) => match project.read_file(&candidate) { Ok(text) => text, Err(_) => continue },
                    };
                    if total + text.len() > 1024 * 1024 { continue; }
                    total += text.len();
                    request["dependencies"].as_array_mut().unwrap().push(json!({
                        "name":candidate.rsplit('/').next(), "source":text
                    }));
                    added = true;
                }
            }
            if !added { break; }
            description = self.bridge(ctx, request.clone())?;
        }
        if let Some(route) = description.get_mut("http").filter(|route| route.is_object()) {
            spring_config::apply(&project, path, route);
        }
        Ok(description)
    }

    fn key(view: &str, ctx: &Invocation) -> Result<(String, String), Error> {
        let project = ctx.project().ok_or_else(|| Error::Invalid("请先打开项目".into()))?;
        Ok((project.root()?, view.to_owned()))
    }

    fn message(&mut self, view: &str, ctx: &Invocation, mut msg: Value) -> Result<Value, Error> {
        let key = Self::key(view, ctx)?;
        let op = msg["op"].as_str().unwrap_or("").to_owned();
        if op == "compileAndReload" && matches!(view, "workbench" | "invoke-dialog") {
            let source = self.selections.get(&key).map(|selection| selection.path.as_str());
            return compile_and_reload(source).map(|_| Value::Null);
        }
        if view == "workbench" {
            match op.as_str() {
                "openSettings" => { host::open_settings(None)?; return Ok(Value::Null); }
                "routeIndex" | "routeBatch" | "openRoute" => return self.routes(ctx, &key.0, &op, &msg),
                _ => {}
            }
        }
        let connection_key = storage_key("connection", &key.0, "");
        let history_key = storage_key("history", &key.0, "");
        let mut recorded_draft = None;
        let mut viewed = None;
        let load = |k: &str| host::storage::get(k).ok().flatten().and_then(|s| serde_json::from_str::<Value>(&s).ok());
        self.applications.entry(key.0.clone()).or_insert_with(|| {
            load(&storage_key("applications", &key.0, "")).and_then(|items| items.as_array().cloned()).unwrap_or_default()
        });
        if matches!(view, "workbench" | "invoke-dialog") && matches!(op.as_str(),
                "requestSettings" | "updateHeader" | "setDefaultAround" | "listAroundScripts" | "readAroundScript") {
            return request_config::handle(&op, ctx, &key.0, self.applications.get(&key.0), &msg);
        }
        if matches!(view, "workbench" | "invoke-dialog" | "reload-dialog") {
            match op.as_str() {
                "checkConnections" if view == "workbench" => {
                    let targets: Vec<_> = self.applications.get(&key.0).into_iter().flatten()
                        .filter(|target| msg["instances"].as_array().is_some_and(|ids| ids.contains(&target["data"]["instance"])))
                        .cloned().collect();
                    if targets.is_empty() { return Ok(json!([])); }
                    let reply = self.bridge(ctx, json!({"op":op,"targets":targets}))?;
                    let states = reply["states"].as_array().filter(|states| states.len() == targets.len())
                        .ok_or_else(|| Error::Failed("无法读取连接状态".into()))?;
                    return Ok(json!(targets.iter().zip(states).map(|(target, state)| {
                        json!({"instance":target["data"]["instance"],"httpPort":target["httpPort"],"tcpPort":target["tcpPort"],"state":state})
                    }).collect::<Vec<_>>()));
                }
                "forgetTargets" | "disconnectTarget" if view == "workbench" => {
                    let ports_match = |t: &Value| t["httpPort"] == msg["httpPort"] && t["tcpPort"] == msg["tcpPort"];
                    let matches = |t: &Value| ports_match(t) && t["data"]["instance"] == msg["instance"];
                    if !self.applications.get(&key.0).into_iter().flatten().any(matches) { return Err(Error::Stale); }
                    if load(&connection_key).as_ref().is_some_and(ports_match) { host::storage::delete(&connection_key)?; }
                    if let Some(targets) = self.applications.get_mut(&key.0) {
                        if op == "disconnectTarget" {
                            for target in targets.iter_mut().filter(|t| matches(t)) {
                                target["disconnected"] = json!(true);
                            }
                        } else {
                            targets.retain(|t| !matches(t));
                        }
                    }
                    self.persist_applications(&key.0)?;
                    return Ok(Value::Null);
                }
                "listLocalJvms" => return self.bridge(ctx, json!({"op":op})),
                "openPermissions" => {
                    host::open_permissions()?;
                    return Ok(Value::Null);
                }
                "attachLocalJvm" | "reconnectLocalJvm" => {
                    if !self.allow_java_agent { return Err(Error::Denied("java.agent".into())); }
                    let previous = if op == "reconnectLocalJvm" {
                        if view != "workbench" { return Err(Error::Stale); }
                        Some(self.applications.get(&key.0).into_iter().flatten()
                            .find(|target| target["data"]["instance"] == msg["instance"] &&
                                target["httpPort"] == msg["httpPort"] && target["tcpPort"] == msg["tcpPort"])
                            .cloned().ok_or(Error::Stale)?)
                    } else { None };
                    let mut request = json!({
                        "op":op, "pid":msg["pid"], "startTime":msg["startTime"],
                        "agentPath":Self::packaged_agent_path()?,
                        "agentSha256":include_str!("../.build/local-agent/agent.sha256").trim(),
                        "tcpPort":if previous.is_some() {0} else {msg["tcpPort"].as_u64().unwrap_or(0)},
                        "httpPort":if previous.is_some() {0} else {msg["httpPort"].as_u64().unwrap_or(0)},
                    });
                    if let Some(old) = &previous {
                        request["jvmEntry"] = json!(old["data"]["jvmEntry"].as_str().ok_or(Error::Stale)?);
                    }
                    let result = self.bridge(ctx, request)?;
                    let ports = json!({"httpPort":result["httpPort"], "tcpPort":result["tcpPort"]});
                    if let Some(old) = &previous {
                        if let Some(targets) = self.applications.get_mut(&key.0) {
                            targets.retain(|target| target != old);
                        }
                    }
                    host::storage::set(&connection_key, &ports.to_string())?;
                    self.remember_application(&key.0, &ports, &result, previous.as_ref().and_then(|old| old["remark"].as_str()))?;
                    return Ok(result);
                }
                _ => {}
            }
        }
        if view == "workbench" && op == "recentSql" {
            let target = self.applications.get(&key.0).into_iter().flatten()
                .find(|t| t["data"]["instance"] == msg["instance"] && t["httpPort"] == msg["httpPort"])
                .ok_or_else(|| Error::Invalid("Please select an attached JVM.".into()))?;
            return self.bridge(ctx, json!({"op":op,"httpPort":target["httpPort"],"instance":target["data"]["instance"]}));
        }
        if view == "workbench" && op == "copySql" {
            let text = msg["text"].as_str().ok_or_else(|| Error::Invalid("Missing SQL text".into()))?;
            if text.len() > 1024*1024 { return Err(Error::Invalid("语句超过宿主剪贴板上限，可在 SQL 详情中选中复制。".into())); }
            host::copy_to_clipboard(text)?;
            return Ok(Value::Null);
        }
        if view == "workbench" && op == "probe" {
            let ports = json!({"httpPort":msg["httpPort"],"tcpPort":msg["tcpPort"]});
            let remark = msg["remark"].as_str().map(str::to_owned);
            let result = self.bridge(ctx, msg)?;
            host::storage::set(&connection_key, &ports.to_string())?;
            self.remember_application(&key.0, &ports, &result, remark.as_deref())?;
            return Ok(result);
        }
        if view == "workbench" && op == "clearHistory" {
            let entries = load(&history_key);
            host::storage::set(&history_key, "[]")?;
            if let Some(items) = entries.as_ref().and_then(Value::as_array) { remove_record_drafts(&key.0, items)?; }
            return Ok(Value::Null);
        }
        if view == "workbench" && matches!(op.as_str(), "history" | "restore") {
            let entries: Vec<Value> = serde_json::from_value(load(&history_key).unwrap_or(json!([])))
                .map_err(|e| Error::Invalid(e.to_string()))?;
            if op == "history" {
                return Ok(Value::Array(entries.into_iter().map(|e| json!({
                    "id":e["id"], "label":e["label"], "at":e["at"], "summary":e["summary"]
                })).collect()));
            }
            let entry = entries.iter().find(|e| e["id"] == msg["tabId"]).ok_or(Error::Stale)?;
            viewed = load(&storage_key("record-viewed", &key.0, entry["id"].as_str().ok_or(Error::Stale)?));
            let path = entry["path"].as_str().ok_or(Error::Stale)?;
            let project = ctx.project().ok_or(Error::Stale)?;
            let source = match project.document(path) { Ok(doc) => doc.text, Err(_) => project.read_file(path)? };
            let offset = entry["offset"].as_u64().ok_or(Error::Stale)? as usize;
            let description = self.describe(ctx, path, source, offset, true)?;
            let id = storage_key("target", path, &signature(&description).to_string());
            if entry["target"] != id { return Err(Error::Invalid("源码位置已变化，请从编辑器重新选择方法".into())); }
            if entry["hasDraft"] == true {
                let record_id = entry["id"].as_str().ok_or(Error::Stale)?;
                recorded_draft = Some(load(&storage_key("record-draft", &key.0, record_id))
                    .ok_or_else(|| Error::NotFound("这条调用记录的表单已丢失".into()))?);
            }
            let selection = Selection {files:vec![], id:id.clone(), path:path.into(), description,
                offset:entry["offset"].as_u64().ok_or(Error::Stale)? as usize};
            self.stop_jobs(&key, ctx.project().as_ref());
            self.add_method_tab(&key.0, &selection);
            self.selections.insert(key.clone(), selection);
        }
        if matches!(view, "workbench" | "invoke-dialog") {
            match op.as_str() {
                "releaseDisplayedResult" => {
                    let tab = msg["tabId"].as_str().or(msg["id"].as_str()).ok_or(Error::Stale)?;
                    self.release_owned(ctx.project().as_ref(), &(key.0.clone(),key.1.clone(),tab.into()));
                    return Ok(Value::Null);
                }
                "readHttp" | "cancelHttp" => return self.read_http(&key, msg["job"].as_u64(), op == "cancelHttp"),
                "readInvocation" => return self.read_invocation(&key, msg["job"].as_u64()),
                "cancelInvocation" => {
                    let job = self.jobs.get(&key).ok_or(Error::Stale)?;
                    if Some(job.id) != msg["job"].as_u64() { return Err(Error::Stale); }
                    self.stop_jobs(&key, ctx.project().as_ref());
                    return Ok(Value::Null);
                }
                _ => {}
            }
        }
        if op == "close" && view == "workbench" {
            let id = msg["tabId"].as_str().ok_or(Error::Stale)?;
            self.release_owned(ctx.project().as_ref(), &(key.0.clone(),key.1.clone(),id.into()));
            let order = self.tab_order.entry(key.0.clone()).or_default();
            let index = order.iter().position(|item| item == id).ok_or(Error::Stale)?;
            order.remove(index);
            let neighbor = order.get(index).or_else(|| order.last()).cloned();
            self.selections.remove(&(key.0.clone(), format!("method:{id}")));
            if self.selections.get(&key).is_some_and(|s| s.id == id) {
                self.stop_jobs(&key, ctx.project().as_ref());
                self.selections.remove(&key);
                let next = neighbor.as_ref().and_then(|id| self.selections.get(&(key.0.clone(), format!("method:{id}")))).cloned();
                if let Some(next) = next { self.selections.insert(key.clone(), next); }
            }
        }
        if view == "workbench" && op == "activate" {
            let id = msg["tabId"].as_str().unwrap_or("");
            let tab = self.selections.get(&(key.0.clone(), format!("method:{id}")))
                .ok_or_else(|| Error::NotFound("方法标签已关闭".into()))?.clone();
            self.stop_jobs(&key, ctx.project().as_ref());
            self.selections.insert(key.clone(), tab);
        }
        let Some(selection) = self.selections.get(&key) else {
            if op == "init" || op == "close" { return Ok(json!({"mode":view,"root":key.0,"empty":true,"connection":load(&connection_key),"applications":self.applications.get(&key.0)})); }
            return Err(Error::Invalid("请从 Java 编辑器选择目标".into()));
        };
        let request_key = storage_key("request", &key.0, &selection.id);
        if matches!(op.as_str(), "init" | "activate" | "close" | "restore") {
            let tabs: Vec<_> = self.tab_order.get(&key.0).into_iter().flatten()
                .filter_map(|id| self.selections.get(&(key.0.clone(),format!("method:{id}"))))
                .map(|s| json!({"id":s.id,"name":s.description["method"],"class":s.description["className"],
                    "parameters":s.description["parameters"],"returnType":s.description["returnType"]})).collect();
            return Ok(json!({"mode":view,"source":selection.description,"path":selection.path,"root":key.0,
                "files":selection.files.iter().map(|(path,_)| path).collect::<Vec<_>>(),"id":selection.id,"tabs":tabs,
                "connection":load(&connection_key),"applications":self.applications.get(&key.0),"draft":load(&request_key),
                "recordedDraft":recorded_draft,"viewed":viewed,"transferredDraft":self.transferred_drafts.remove(&key)}));
        }
        if msg.get("id").is_some_and(|id| id != &selection.id) { return Err(Error::Stale); }
        if op == "startHttp" && matches!(view,"workbench" | "invoke-dialog") && selection.description["http"].is_object() {
            let tab = selection.id.clone();
            return self.start_http(ctx, &key, &tab, &msg["request"]);
        }
        if matches!(op.as_str(), "addFile" | "changedFiles") && view == "reload-dialog" {
            let resource = msg["kind"] == "resource";
            let project = ctx.project().ok_or(Error::Stale)?;
            let selection = self.selections.get_mut(&key).ok_or(Error::Stale)?;
            if op == "changedFiles" {
                let changes = git_changes(&project, resource)?;
                let mut additions = Vec::new();
                for (path, status) in &changes {
                    let existing = selection.files.iter().find(|(p, _)| p == path);
                    let revision = if *status == "D" {
                        Revision::Deleted
                    } else if existing.is_some_and(|(_, r)| !matches!(r, Revision::Deleted)) {
                        continue;
                    } else {
                        file_revision(&project, path)?
                    };
                    additions.push((path.clone(), revision));
                }
                for (path, revision) in additions {
                    if let Some((_, current)) = selection.files.iter_mut().find(|(p,_)| p == &path) {
                        *current = revision;
                    } else {
                        selection.files.push((path, revision));
                    }
                }
                let result = if msg["withStatus"] == true {
                    changes.into_iter().map(|(path, status)| json!({ "path":path, "status":status })).collect()
                } else {
                    changes.into_iter().filter(|(_,status)| *status != "D").map(|(path,_)| json!(path)).collect()
                };
                return Ok(Value::Array(result));
            }
            let filters = if resource { vec![] } else {
                vec![openidea_plugin::FileFilter { name:"Java".into(), extensions:vec!["java".into()] }]
            };
            let dialog = openidea_plugin::FileDialog { filters, ..Default::default() };
            let title = if resource { "选择 src/main/resources 内的资源" } else { "选择项目 Java 文件" };
            let Some(path) = host::pick_file(title, &dialog)? else { return Ok(Value::Null); };
            if !matches_kind(&path, resource) { return Err(Error::Invalid(title.into())); }
            if !selection.files.iter().any(|(p,_)| p == &path) {
                selection.files.push((path.clone(), file_revision(&project, &path)?));
            }
            return Ok(json!(path));
        }
        match op.as_str() {
            "deployDiff" if view == "reload-dialog" => {
                let (path, revision) = selection.files.iter()
                    .find(|(path,_)| Some(path.as_str()) == msg["path"].as_str())
                    .ok_or_else(|| Error::Invalid("请选择列表中的文件".into()))?;
                show_deploy_diff(&ctx.project().ok_or(Error::Stale)?, path, revision)?;
                return Ok(Value::Null);
            }
            "chooseParameterFile" if view != "reload-dialog" => {
                return Ok(json!(host::pick_file("Choose file path", &Default::default())?));
            }
            "completeClass" if view != "reload-dialog" => {
                let prefix = msg["prefix"].as_str().unwrap_or("").trim();
                if prefix.is_empty() || prefix.len() > 120 || !prefix.chars().all(|c| c.is_alphanumeric() || c == '_' || c == '$') {
                    return Ok(json!([]));
                }
                let project = ctx.project().ok_or(Error::Stale)?;
                let mut paths = std::collections::BTreeSet::new();
                for symbol in project.symbols(prefix, 200)? {
                    if matches!(symbol.kind.as_str(), "class" | "enum" | "interface" | "struct")
                        && symbol.location.path.ends_with(".java") { paths.insert(symbol.location.path); }
                }
                paths.extend(project.find_files(&format!("**/{prefix}*.java"), 100)?);
                let mut names = std::collections::BTreeSet::new();
                let lower = prefix.to_lowercase();
                for path in paths.into_iter().take(100) {
                    let source = project.document(&path).map(|d| d.text).or_else(|_| project.read_file(&path));
                    if let Ok(source) = source {
                        names.extend(gutter::declared_types(&source).into_iter().filter(|name|
                            name.rsplit('.').next().unwrap_or(name).to_lowercase().starts_with(&lower)));
                    }
                    if names.len() >= 100 { break; }
                }
                return Ok(json!(names.into_iter().take(100).collect::<Vec<_>>()));
            }
            "copyRequest" if view != "reload-dialog" => {
                let text = msg["text"].as_str().ok_or_else(|| Error::Invalid("没有可复制的参数".into()))?;
                host::copy_to_clipboard(text)?;
                return Ok(Value::Null);
            }
            "traceLocation" | "traceOpen" if view != "reload-dialog" => {
                let path = selection.path.clone();
                return self.trace_location(ctx, &key, &path, &op, &msg);
            }
            "locate" if view != "reload-dialog" => {
                let project = ctx.project().ok_or(Error::Stale)?;
                let text = project.read_file(&selection.path)?;
                let pos = openidea_plugin::text::position_utf16(&text, selection.offset as u32).ok_or(Error::Stale)?;
                host::open_location(&selection.path, pos.line, pos.character)?;
                return Ok(Value::Null);
            }
            "transfer" if view != "reload-dialog" => {
                let next = if view == "workbench" { "invoke-dialog" } else { "workbench" };
                let tab = selection.clone();
                if msg["draft"].to_string().len() > 512 * 1024 { return Err(Error::Invalid("请求超过 512 KiB".into())); }
                let target = (key.0.clone(),next.to_owned());
                if self.jobs.contains_key(&target) || self.http_jobs.contains_key(&target) { return Err(Error::Invalid("目标窗口正在执行方法".into())); }
                if next == "workbench" {
                    self.add_method_tab(&key.0, &tab);
                }
                self.selections.insert(target.clone(),tab);
                self.transferred_drafts.insert(target,msg["draft"].clone());
                host::reveal_view(next)?;
                let _ = host::post_view_message(next,&json!({"event":"selection","root":key.0}).to_string());
                return Ok(Value::Null);
            }
            "recordViewed" if view != "reload-dialog" => {
                let id = msg["recordId"].as_str().ok_or(Error::Stale)?;
                let kind = msg["kind"].as_str().filter(|s| matches!(*s,"ToString"|"JSON")).ok_or(Error::Stale)?;
                let text = msg["text"].as_str().ok_or(Error::Stale)?;
                if text.len() > 256 * 1024 { return Err(Error::Invalid("结果超过 256 KiB，无法保存到历史".into())); }
                if !load(&history_key).and_then(|rows| rows.as_array().map(|rows|
                    rows.iter().any(|r| r["id"] == id && r["target"] == selection.id))).unwrap_or(false) { return Err(Error::Stale); }
                let key = storage_key("record-viewed", &key.0, id);
                let mut snapshot = load(&key).unwrap_or(json!({}));
                snapshot[kind] = json!(text);
                host::storage::set(&key,&snapshot.to_string())?;
                return Ok(Value::Null);
            }
            "record" if view != "reload-dialog" => {
                let mut entries: Vec<Value> = serde_json::from_value(load(&history_key).unwrap_or(json!([])))
                    .map_err(|e| Error::Invalid(e.to_string()))?;
                let desc = &selection.description;
                let params = desc["parameters"].as_array().into_iter().flatten()
                    .filter_map(|p| p["type"].as_str()).collect::<Vec<_>>().join(", ");
                let label = format!("{}.{}({})", desc["className"].as_str().unwrap_or(""), desc["method"].as_str().unwrap_or(""), params);
                let summary: String = msg["summary"].as_str().unwrap_or("").chars().take(160).collect();
                let at = msg["at"].as_u64().unwrap_or_default();
                let record_id = storage_key("record", &selection.id, &format!("{at}/{}", msg["seq"]));
                if entries.iter().any(|entry| entry["id"] == record_id) { return Ok(json!({"recordId":record_id})); }
                let snapshot_key = storage_key("record-draft", &key.0, &record_id);
                let draft = msg.get("draft").filter(|v| v.is_object()).map(Value::to_string)
                    .filter(|s| s.len() <= 512 * 1024);
                if let Some(text) = &draft { host::storage::set(&snapshot_key, text)?; }
                entries.insert(0,json!({"id":record_id,"target":selection.id,"label":label,"hasDraft":draft.is_some(),
                    "summary":summary,"at":at,"path":selection.path,"offset":selection.offset}));
                let expired = entries.split_off(entries.len().min(50));
                if let Err(error) = host::storage::set(&history_key,&json!(entries).to_string()) {
                    if draft.is_some() { let _ = host::storage::delete(&snapshot_key); }
                    return Err(error);
                }
                remove_record_drafts(&key.0, &expired)?;
                return Ok(json!({"recordId":record_id}));
            }
            "save" if view != "reload-dialog" => {
                let draft = msg["draft"].to_string();
                if draft.len() > 512 * 1024 { return Err(Error::Invalid("请求超过 512 KiB".into())); }
                host::storage::set(&request_key, &draft)?;
                return Ok(json!({}));
            }
            "connect" | "poll" => {}
            "inspect" | "invoke" if view != "reload-dialog" => {}
            "compile" | "reload" if view == "reload-dialog" => {
                let project = ctx.project().ok_or_else(|| Error::Invalid("项目已关闭".into()))?;
                let fallback = vec![json!(selection.path)];
                let paths = msg["paths"].as_array().unwrap_or(&fallback);
                if paths.is_empty() || paths.len() > 32 { return Err(Error::Invalid("请选择 1 到 32 个 Java 文件".into())); }
                let mut files = Vec::new();
                let resource = msg["kind"] == "resource";
                if resource && op != "reload" { return Err(Error::Invalid("资源文件无需编译".into())); }
                for path in paths {
                    let (path, revision) = selection.files.iter().find(|(p,_)| Some(p.as_str()) == path.as_str())
                        .ok_or_else(|| Error::Invalid("请选择列表中的文件".into()))?;
                    if !matches_kind(path, resource) { return Err(Error::Invalid("文件与所选类型不一致".into())); }
                    let bytes = selected_bytes(&project, path, revision)?;
                    if resource {
                        if bytes.len() > 1 << 20 { return Err(Error::Invalid(format!("单个资源超过 Agent 的 1 MiB 限制：{path}"))); }
                        let name = resource_name(path).unwrap();
                        if files.iter().any(|f: &Value| f["name"] == name) {
                            return Err(Error::Invalid(format!("多个资源将写入同一路径：{name}")));
                        }
                        files.push(json!({"name":name,"base64":base64(&bytes)}));
                    } else {
                        let text = String::from_utf8(bytes).map_err(|_| Error::Invalid(format!("需要 UTF-8 源文件：{path}")))?;
                        files.push(json!({"name":path.rsplit('/').next(),"source":text}));
                    }
                }
                // Only bytes read by the host from the selected project paths can be deployed.
                msg.as_object_mut().unwrap().remove("resources");
                msg.as_object_mut().unwrap().remove("sources");
                msg[if resource { "resources" } else { "sources" }] = json!(files);
            }
            _ => return Err(Error::Invalid("当前窗口不支持此操作".into())),
        }
        for (key, value) in signature(&selection.description).as_object().into_iter().flatten() {
            msg[key] = value.clone();
        }
        if op == "invoke" {
            msg["headers"] = request_config::merged(&key.0, self.applications.get(&key.0), &msg)?;
            if self.jobs.contains_key(&key) || self.http_jobs.contains_key(&key) { return Err(Error::Invalid("此窗口的上一次调用仍在进行".into())); }
            let owner = (key.0.clone(),key.1.clone(),selection.id.clone());
            msg["streamEvents"] = json!(true);
            msg["streamingReturn"] = json!(selection.description["streaming"] == true);
            self.release_owned(ctx.project().as_ref(), &owner);
            let command = host::Command::new("java").args(self.bridge_args()?);
            let child = jobs::start_bridge(&command, ctx.project().as_ref(), &msg.to_string())?;
            self.next_job += 1;
            let target = json!({"httpPort":msg["httpPort"], "tcpPort":msg["tcpPort"], "instance":msg["instance"]});
            self.jobs.insert(key, jobs::InvokeJob::new(self.next_job, child, owner, target));
            return Ok(json!({"job":self.next_job}));
        }
        let ports = json!({"httpPort":msg["httpPort"],"tcpPort":msg["tcpPort"]});
        let result = self.bridge(ctx, msg)?;
        if op == "connect" {
            host::storage::set(&connection_key, &ports.to_string())?;
            self.remember_application(&key.0, &ports, &result, None)?;
        }
        Ok(result)
    }
}

impl Plugin for DebugTools {
    fn activate(&mut self, ctx: &openidea_plugin::Context) -> Result<(), Error> {
        self.allow_java_agent = ctx.has("java.agent");
        Ok(())
    }

    fn deactivate(&mut self) {
        for project in host::projects().unwrap_or_default() {
            let Ok(root) = project.root() else { continue };
            for view in ["workbench","invoke-dialog"] {
                let key = (root.clone(),view.into());
                self.stop_jobs(&key,Some(&project));
                self.release_view(&key,Some(&project));
            }
        }
    }

    fn run_command(&mut self, id: &str, ctx: &Invocation, argument: Option<&str>) -> Result<Option<String>, Error> {
        if id == "compile-and-reload" {
            let source = ctx.editor().map(|editor| editor.path());
            return compile_and_reload(source.as_deref());
        }
        let view = match id {
            "invoke" => "workbench",
            "invoke-popup" => "invoke-dialog",
            "reload" => "reload-dialog",
            _ => return Err(Error::NotFound(id.into())),
        };
        let editor = ctx.editor().ok_or_else(|| Error::Invalid("请先打开 Java 源文件".into()))?;
        let path = editor.path();
        if !path.ends_with(".java") { return Err(Error::Invalid("请选择 Java 源文件".into())); }
        let doc = editor.document()?;
        let gutter = if id == "invoke" {
            argument.map(|raw| gutter::Target::decode(raw, &path, doc.version)).transpose()?
        } else { None };
        let offset = if let Some(target) = &gutter {
            target.offset
        } else {
            let caret = editor.selections()?.first().copied().unwrap_or_default().start;
            doc.text_in(Range::new(Position::default(), caret))
                .ok_or_else(|| Error::Invalid("光标位置无效".into()))?.encode_utf16().count()
        };
        let description = self.describe(ctx, &path, doc.text, offset, view != "reload-dialog")?;
        if let Some(target) = gutter { target.check(&description)?; }
        let key = Self::key(view, ctx)?;
        let mut files = vec![(path.clone(),Revision::Editor(doc.version))];
        if view == "reload-dialog" {
            let project = ctx.project().ok_or_else(|| Error::Invalid("请打开项目".into()))?;
            for item in host::open_editors()? {
                if item.path != path && (item.path.ends_with(".java") || resource_name(&item.path).is_some()) {
                    if let Ok(other) = project.document(&item.path) { files.push((item.path,Revision::Editor(other.version))); }
                }
            }
        }
        let id = storage_key("target", &path, &signature(&description).to_string());
        let selection = Selection {path, files, id:id.clone(), description, offset};
        if view == "workbench" {
            self.add_method_tab(&key.0, &selection);
        }
        self.stop_jobs(&key, ctx.project().as_ref());
        let project_root = key.0.clone();
        self.selections.insert(key, selection);
        host::reveal_view(view)?;
        if view == "workbench" {
            let _ = host::post_view_message(view, &json!({"event":"selection","root":project_root}).to_string());
        }
        Ok(None)
    }
}

impl Views for DebugTools {
    fn render(&mut self, _: &str, _: Option<Viewport>, _: &Invocation) -> Result<View, Error> {
        Ok(View::new(Body::Message(String::new())))
    }

    fn handle(&mut self, view: &str, event: ViewEvent, ctx: &Invocation) -> Result<(), Error> {
        if event.closed() {
            let key = Self::key(view, ctx)?;
            self.stop_jobs(&key, ctx.project().as_ref());
            self.release_view(&key, ctx.project().as_ref());
            if view != "workbench" { self.selections.remove(&key); }
        } else if let ViewEvent::Message(raw) = event {
            let msg: Value = serde_json::from_str(&raw).map_err(|e| Error::Invalid(e.to_string()))?;
            let op = msg["op"].clone();
            let seq = msg["seq"].clone();
            let reply = match self.message(view, ctx, msg) {
                Ok(data) => json!({"op":op,"seq":seq,"data":data}),
                Err(e) => json!({"op":op,"seq":seq,"error":e.to_string()}),
            };
            host::post_view_message(view, &reply.to_string())?;
        }
        Ok(())
    }
}

register_plugin!(DebugTools, views, language_features);

#[cfg(test)]
mod tests {
    use super::*;
    use openidea_plugin::{mock::MockHost, ProcessOutput};

    #[test]
    fn compile_and_reload_delegates_to_the_native_debugger_action() {
        use std::cell::Cell;
        use std::rc::Rc;

        let host = MockHost::install().with_capabilities(&["ide.commands"]);
        let calls = Rc::new(Cell::new(0));
        let observed = calls.clone();
        host.on_command("debug.reloadChangedClasses", move |argument| {
            assert_eq!(argument, None);
            observed.set(observed.get() + 1);
            Ok(None)
        });
        let mut plugin = DebugTools::default();
        plugin.run_command("compile-and-reload", &host.invocation(), None).unwrap();
        assert_eq!(calls.get(), 1);
    }

    #[test]
    fn compile_and_reload_requires_command_capability() {
        let host = MockHost::install().with_capabilities(&["editor.read"]);
        let mut plugin = DebugTools::default();
        assert!(matches!(
            plugin.run_command("compile-and-reload", &host.invocation(), None),
            Err(Error::Denied(message)) if message.contains("ide.commands")
        ));
    }

    #[test]
    fn compile_and_reload_can_use_the_current_java_file() {
        let host = MockHost::install().with_capabilities(&["editor.read", "ide.commands"]);
        let source = "/workspace/Order.java";
        host.set_setting("hotSwapCurrentFile", "true");
        let mut plugin = DebugTools::default();
        assert!(matches!(plugin.run_command("compile-and-reload", &host.invocation(), None), Err(Error::Invalid(_))));
        host.open_editor(source, "java", "class Order {}", &[]);
        host.on_command("build.compileFile", move |argument| {
            assert_eq!(argument, Some(source));
            Ok(Some("sent".into()))
        });
        assert_eq!(plugin.run_command("compile-and-reload", &host.invocation(), None).unwrap().as_deref(), Some("sent"));
    }

    #[test]
    fn reload_uses_the_selected_editor_revision() {
        let host = MockHost::install().with_capabilities(&["editor.read", "project.read", "process:java"]);
        host.set_project_root(Some("/workspace"));
        let source = "class A { int value() { return 1; } }";
        host.open_editor("/workspace/A.java", "java", source, &[(0, 18, 0, 18)]);
        host.on_process("java", |_, stdin| {
            let req: Value = serde_json::from_str(stdin.unwrap()).unwrap();
            let result = match req["op"].as_str().unwrap() {
                "describe" => json!({"className":"A"}),
                "reload" => {
                    assert_eq!(req["sources"][0]["source"], "class A { int value() { return 1; } }");
                    assert_eq!(req["className"], "A");
                    json!({"state":"QUEUED"})
                }
                op => panic!("Unexpected operation {op}"),
            };
            Ok(ProcessOutput { status:Some(0), stdout:result.to_string(), stderr:String::new() })
        });
        let mut plugin = DebugTools::default();
        plugin.run_command("reload", &host.invocation(), None).unwrap();
        assert_eq!(host.revealed_views(), ["reload-dialog"]);
        let send = |plugin: &mut DebugTools| {
            plugin.handle("reload-dialog", ViewEvent::Message(json!({"op":"reload"}).to_string()), &host.invocation()).unwrap();
            let messages = host.view_messages();
            serde_json::from_str::<Value>(&messages.last().unwrap().1).unwrap()
        };
        assert_eq!(send(&mut plugin)["data"]["state"], "QUEUED");
        host.type_in_editor(" ");
        assert!(send(&mut plugin)["error"].as_str().unwrap().contains("文件已更新"));
        assert_eq!(host.process_runs().len(), 2);
    }
    #[test]
    fn git_selection_sends_only_current_project_resource_bytes() {
        let host = MockHost::install().with_capabilities(&["editor.read","project.read","process:git","process:java"]);
        let path = "/workspace/src/main/resources/a file.bin";
        host.set_project_root(Some("/workspace"));
        host.open_editor("/workspace/A.java","java","class A {}",&[]);
        host.add_file_bytes(path,&[0xff,0x80]);
        host.on_process("git", |args,_| {
            let output = if args[0] == "rev-parse" { "/workspace\n" } else {
                " M A.java\0?? src/main/resources/a file.bin\0 D src/main/resources/gone.bin\0"
            };
            Ok(ProcessOutput { status:Some(0),stdout:output.into(),stderr:String::new() })
        });
        host.on_process("java",|_,input| {
            let req: Value = serde_json::from_str(input.unwrap()).unwrap();
            let data = if req["op"] == "describe" { json!({"className":"A"}) } else {
                assert_eq!(req["resources"],json!([{"name":"a file.bin","base64":"/4A="}]));
                assert!(req.get("sources").is_none());
                json!({"state":"QUEUED"})
            };
            Ok(ProcessOutput { status:Some(0),stdout:data.to_string(),stderr:String::new() })
        });
        let mut plugin = DebugTools::default();
        plugin.run_command("reload",&host.invocation(),None).unwrap();
        assert_eq!(plugin.message("reload-dialog",&host.invocation(),json!({"op":"changedFiles","kind":"resource"})).unwrap(),json!([path]));
        let request = json!({"op":"reload","kind":"resource","paths":[path],"resources":[{"name":"wrong","base64":"bad"}]});
        assert_eq!(plugin.message("reload-dialog",&host.invocation(),request.clone()).unwrap()["state"],"QUEUED");
        host.add_file_bytes(path,&[0x42]);
        assert!(plugin.message("reload-dialog",&host.invocation(),request).is_err());
    }

    #[test]
    fn git_diff_uses_head_and_the_editor_and_deleted_paths_cannot_deploy() {
        use std::{fs, path::Path, process::Command, time::{SystemTime, UNIX_EPOCH}};

        // Execute the same Git arguments as a plugin in a nested project, without relying on user configuration.
        fn run_git(cwd: &Path, args: &[String]) -> ProcessOutput {
            let output = Command::new("git").current_dir(cwd)
                .env("GIT_CONFIG_NOSYSTEM", "1").env("GIT_CONFIG_GLOBAL", "/dev/null")
                .args(["-c", "user.name=Fixture", "-c", "user.email=fixture@example.invalid", "-c", "core.hooksPath=/dev/null"])
                .args(args).output().unwrap();
            ProcessOutput {status: output.status.code(), stdout: String::from_utf8(output.stdout).unwrap(),
                stderr: String::from_utf8(output.stderr).unwrap()}
        }
        let unique = SystemTime::now().duration_since(UNIX_EPOCH).unwrap().as_nanos();
        let repo = std::env::temp_dir().join(format!("openidea-git-diff-{}-{unique}", std::process::id()));
        let module = repo.join("module");
        fs::create_dir_all(&module).unwrap();
        // git rev-parse resolves macOS's /var -> /private/var alias.
        let module = fs::canonicalize(module).unwrap();
        let git = |args: &[&str]| {
            let args = args.iter().map(|arg| arg.to_string()).collect::<Vec<_>>();
            let output = run_git(module.parent().unwrap(), &args);
            assert_eq!(output.status, Some(0), "{}", output.stderr);
        };
        let path = |name: &str| module.join(name).to_str().unwrap().to_owned();
        let modified = path("[M] space.java");
        let deleted = path("Deleted.java");
        let added = path("新增.java");
        let omitted = path("OnlyInIndex.java");
        git(&["init", "-q"]);
        fs::write(&modified, "HEAD\n").unwrap();
        fs::write(&deleted, "deleted at HEAD\n").unwrap();
        fs::write(&added, "new\n").unwrap();
        let host = MockHost::install().with_capabilities(&["editor.read","project.read","process:git","process:java"]);
        host.set_project_root(module.to_str());
        host.open_editor(&modified, "java", "disk version\n", &[]);
        host.add_file_bytes(&added, b"new\n");
        host.add_file_bytes(&deleted, b"deleted at HEAD\n");
        let cwd = module.clone();
        host.on_process("git", move |args, _| Ok(run_git(&cwd, args)));
        host.on_process("java", |_, stdin| {
            let request: Value = serde_json::from_str(stdin.unwrap()).unwrap();
            assert_eq!(request["op"], "describe");
            Ok(ProcessOutput {status:Some(0),stdout:json!({"className":"Demo"}).to_string(),stderr:String::new()})
        });
        let mut plugin = DebugTools::default();
        plugin.run_command("reload",&host.invocation(),None).unwrap();
        let mut message = |request| plugin.message("reload-dialog",&host.invocation(),request);
        let changes = json!({"op":"changedFiles","withStatus":true});
        let diff = |file: &str| json!({"op":"deployDiff","path":file});

        // On an unborn branch there is no left side even for an added file.
        message(changes.clone()).unwrap();
        message(diff(&added)).unwrap();
        assert_eq!(host.opened_diffs()[0].0.left, None);

        git(&["add","--","module/[M] space.java","module/Deleted.java"]);
        git(&["commit","-qm","Fixture"]);
        fs::write(&modified,"disk version\n").unwrap();
        fs::remove_file(&deleted).unwrap();
        fs::write(&omitted,"index only\n").unwrap();
        git(&["add","--","module/OnlyInIndex.java"]);
        fs::remove_file(&omitted).unwrap();
        assert_eq!(message(changes).unwrap(),json!([
            {"path":deleted,"status":"D"}, {"path":modified,"status":"M"}, {"path":added,"status":"A"}
        ]));
        host.type_in_editor("unsaved");
        for file in [&added,&deleted,&modified] { message(diff(file)).unwrap(); }
        let diffs = host.opened_diffs();
        assert_eq!(diffs.len(),4);
        let sides = |i:usize| (diffs[i].0.left.as_deref(),diffs[i].0.right.as_deref());
        assert_eq!(sides(1),(None,Some("new\n")));
        assert_eq!(sides(2),(Some("deleted at HEAD\n"),None));
        assert_eq!(sides(3),(Some("HEAD\n"),Some("disk version\nunsaved")));
        assert_eq!(diffs[3].1.as_deref(),Some("[M] space.java"));
        let before = host.process_runs().len();
        let denied = message(json!({"op":"reload","paths":[deleted]})).unwrap_err();
        assert!(denied.to_string().contains("已删除"));
        let outside = path("NotInList.java");
        assert!(message(diff(&outside)).unwrap_err().to_string().contains("列表"));
        assert!(message(json!({"op":"reload","paths":[outside]})).unwrap_err().to_string().contains("列表"));
        assert_eq!(host.process_runs().len(),before);
        fs::remove_dir_all(repo).unwrap();
    }

}
