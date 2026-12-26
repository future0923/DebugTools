use openidea_plugin::host;
use serde_json::{json,Value};
use std::collections::HashMap;

fn values(text: &str) -> HashMap<String,String> {
    let mut values = HashMap::new();
    let mut levels: Vec<(usize,&str)> = Vec::new();
    for line in text.lines() {
        let line = line.split('#').next().unwrap_or("");
        let indent = line.len() - line.trim_start_matches(' ').len();
        let Some((key,value)) = line.trim().split_once(':') else { continue };
        let key = key.trim();
        if key.is_empty() {continue;}
        while levels.last().is_some_and(|(level,_)| *level >= indent) {levels.pop();}
        if value.trim().is_empty() {levels.push((indent,key)); continue;}
        let path = levels.iter().map(|(_,name)| *name).chain(std::iter::once(key)).collect::<Vec<_>>().join(".");
        if matches!(path.as_str(),"server.port"|"server.servlet.context-path"|"spring.profiles.active") {
            values.insert(path,value.trim().trim_matches(['\'','"']).into());
        }
    }
    values
}

pub(super) fn apply(project: &host::Project, source: &str, route: &mut Value) {
    let Ok(root) = project.root() else {return};
    let module = source.rsplit_once("/src/main/").map(|(module,_)|module).unwrap_or(&root);
    let mut profile = String::new();
    for is_profile in [false,true] {
        if is_profile && (profile.is_empty() || !profile.chars().all(|c| c.is_alphanumeric() || matches!(c,'-'|'_'|'.'))) {break;}
        let suffix = if is_profile {format!("-{profile}")} else {String::new()};
        for name in ["bootstrap","application"] {
            for ext in ["yml","yaml"] {
                let path = format!("{module}/src/main/resources/{name}{suffix}.{ext}");
                if let Ok(text) = project.document(&path).map(|doc|doc.text).or_else(|_|project.read_file(&path)) {
                    let config = values(&text);
                    if let Some(port) = config.get("server.port").and_then(|s| s.parse::<u16>().ok()).filter(|p| *p!=0) {route["port"]=json!(port);}
                    if let Some(value) = config.get("server.servlet.context-path") {
                        let path=value.trim_matches('/');
                        route["contextPath"]=json!(if path.is_empty(){String::new()}else{format!("/{path}")});
                    }
                    if !is_profile && let Some(names) = config.get("spring.profiles.active") {
                        profile = names.split(',').next().unwrap_or("").trim().to_owned();
                    }
                }
            }
        }
    }
}
