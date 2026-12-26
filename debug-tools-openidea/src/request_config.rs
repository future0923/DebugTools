use super::storage_key;
use openidea_plugin::{host, Error, Invocation};
use serde_json::{json, Map, Value};

const SCRIPTS: &str = ".idea/DebugTools/MethodAround/";

fn setting(key: &str) -> Result<Value, Error> {
    match host::storage::get(key)? {
        Some(text) => serde_json::from_str(&text).map_err(|e| Error::Invalid(e.to_string())),
        None => Ok(json!({})),
    }
}

fn connection_key(root: &str, targets: Option<&Vec<Value>>, msg: &Value) -> Option<String> {
    let id = msg["instance"].as_str()?;
    targets?.iter().find(|t| t["data"]["instance"] == id && t["httpPort"] == msg["httpPort"] && t["tcpPort"] == msg["tcpPort"])?;
    Some(storage_key("request-config", root, id))
}

fn script_names(project: &host::Project) -> Result<Vec<String>, Error> {
    let prefix = format!("{}/{SCRIPTS}", project.root()?.trim_end_matches('/'));
    let mut names: Vec<String> = project.find_files(&format!("{SCRIPTS}**/*.java"), 512)?.into_iter()
        .filter_map(|path| path.strip_prefix(&prefix).map(str::to_owned)).collect();
    names.sort();
    Ok(names)
}

fn script_path(project: &host::Project, msg: &Value) -> Result<String, Error> {
    let name = msg["name"].as_str().ok_or(Error::Stale)?;
    if !name.ends_with(".java") || name.contains(['\\', ':']) || name.chars().any(char::is_control)
        || name.split('/').any(|p| matches!(p, "" | "." | "..")) {
        return Err(Error::Invalid("请选择项目 Method Around 目录中的 Java 脚本".into()));
    }
    Ok(format!("{}/{SCRIPTS}{name}", project.root()?.trim_end_matches('/')))
}

pub(super) fn handle(op: &str, ctx: &Invocation, root: &str, targets: Option<&Vec<Value>>, msg: &Value) -> Result<Value, Error> {
    let project = ctx.project().ok_or(Error::Stale)?;
    if op == "listAroundScripts" { return Ok(json!(script_names(&project)?)); }
    if op == "readAroundScript" {
        let path = script_path(&project, msg)?;
        let text = match project.document(&path) { Ok(doc) => doc.text, Err(_) => project.read_file(&path)? };
        if text.len() > 512 * 1024 { return Err(Error::Invalid("脚本超过 512 KiB".into())); }
        return Ok(Value::String(text));
    }

    let app_key = connection_key(root, targets, msg);
    let global_key = "request-config.global";
    if op == "requestSettings" {
        return Ok(json!({"global":setting(global_key)?, "connection":app_key.as_deref().map(setting).transpose()?}));
    }
    let key = match msg["scope"].as_str() {
        Some("global") if op == "updateHeader" => global_key,
        Some("connection") => app_key.as_deref().ok_or_else(|| Error::Invalid("请先连接目标 JVM".into()))?,
        _ => return Err(Error::Invalid("未知设置范围".into())),
    };
    let mut config = setting(key)?;
    if op == "setDefaultAround" {
        if !msg["name"].as_str().unwrap_or("").is_empty() {
            let path = script_path(&project, msg)?;
            if !project.exists(&path)? { return Err(Error::NotFound("脚本已被移除，请刷新列表".into())); }
        }
        config["defaultScript"] = json!(msg["name"].as_str().unwrap_or(""));
    } else {
        let name = msg["name"].as_str().unwrap_or("").trim();
        if name.is_empty() || name.len() > 256 || name.chars().any(char::is_control) {
            return Err(Error::Invalid("请输入有效的 Header 名称".into()));
        }
        if !config["headers"].is_object() { config["headers"] = json!({}); }
        let headers = config["headers"].as_object_mut().unwrap();
        if let Some(value) = msg["value"].as_str() {
            if value.len() > 16 * 1024 || value.contains(['\r','\n']) { return Err(Error::Invalid("Header 值过长或含有换行".into())); }
            headers.insert(name.into(), json!(value));
        } else { headers.remove(name); }
    }
    host::storage::set(key, &config.to_string())?;
    Ok(config)
}

pub(super) fn merged(root: &str, targets: Option<&Vec<Value>>, msg: &Value) -> Result<Value, Error> {
    let mut headers = Map::new();
    let global = setting("request-config.global")?;
    let connection = connection_key(root, targets, msg).as_deref().map(setting).transpose()?.unwrap_or_default();
    for table in [&global["headers"], &connection["headers"], &msg["headers"]] {
        if let Some(values) = table.as_object() {
            for (name, value) in values { headers.insert(name.clone(), value.clone()); }
        }
    }
    Ok(Value::Object(headers))
}
