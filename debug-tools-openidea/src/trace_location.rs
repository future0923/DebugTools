use super::{content_hash, project_source, DebugTools};
use openidea_plugin::{host, Error, Invocation, Position, TextQuery};
use serde_json::{json, Value};
use std::collections::BTreeSet;

pub(super) struct Location {
    ticket: String,
    path: String,
    revision: u64,
    position: Position,
}

#[cfg(test)]
mod tests {
    use super::*;
    use openidea_plugin::{mock::MockHost, ProcessOutput};

    #[test]
    fn opening_requires_the_resolved_ticket_and_the_same_editor_contents() {
        let host = MockHost::install().with_capabilities(&["project.read","editor.read","process:java"]);
        let path = "/work/demo/A.java";
        let text = "package demo;\nclass A { void test() {} }";
        host.set_project_root(Some("/work")); host.add_file(path,text);
        host.open_editor(path,"java",text,&[(0,0,0,0)]);
        host.on_process("java",|_, input| {
            let req: Value = serde_json::from_str(input.unwrap()).unwrap();
            assert_eq!(req["className"], "demo.A");
            assert_eq!(req["files"].as_array().unwrap().len(),1);
            Ok(ProcessOutput {status:Some(0),stdout:json!({"matches":[{"index":0,"offset":29}]}).to_string(),stderr:String::new()})
        });
        let mut plugin = DebugTools::default();
        let key = ("/work".into(),"workbench".into());
        let request = json!({"seq":"view/8","className":"demo.A","methodName":"test","methodSignature":"test(): void"});
        let ticket = plugin.trace_location(&host.invocation(),&key,path,"traceLocation",&request).unwrap();
        assert!(plugin.trace_location(&host.invocation(),&key,path,"traceOpen",&json!({"ticket":"stale"})).is_err());
        plugin.trace_location(&host.invocation(),&key,path,"traceOpen",&ticket).unwrap();
        assert_eq!(host.opened_locations(),vec![(path.to_owned(),1,15)]);
        host.open_editor(path,"java",&format!("// changed\n{text}"),&[(0,0,0,0)]);
        assert!(plugin.trace_location(&host.invocation(),&key,path,"traceOpen",&ticket).is_err());
        assert_eq!(host.opened_locations().len(),1);
    }
}

impl DebugTools {
    pub(super) fn trace_location(&mut self, ctx: &Invocation, key: &(String,String), active: &str,
                                 op: &str, msg: &Value) -> Result<Value,Error> {
        let project = ctx.project().ok_or(Error::Stale)?;
        if op == "traceOpen" {
            let location = self.trace_locations.get(key).filter(|location| Some(location.ticket.as_str()) == msg["ticket"].as_str())
                .ok_or(Error::Stale)?;
            if content_hash(project_source(&project,&location.path)?.as_bytes()) != location.revision {
                return Err(Error::Invalid("源码已更新，请重新定位追踪方法。".into()));
            }
            host::open_location(&location.path, location.position.line, location.position.character)?;
            return Ok(Value::Null);
        }
        self.trace_locations.remove(key);
        let class = msg["className"].as_str().filter(|s| !s.is_empty() && s.len() <= 1024 &&
            s.chars().all(|c| c.is_alphanumeric() || matches!(c, '.'|'$'|'_'))).ok_or(Error::Stale)?;
        let method = msg["methodName"].as_str().filter(|s| !s.is_empty() && s.len() <= 512).ok_or(Error::Stale)?;
        let signature = msg["methodSignature"].as_str().filter(|s| !s.is_empty() && s.len() <= 8192).ok_or(Error::Stale)?;
        let top = class.rsplit('.').next().unwrap().split('$').next().filter(|n| !n.is_empty()).ok_or(Error::Stale)?;
        let mut paths: BTreeSet<_> = project.find_files(&format!("**/{top}.java"),64)?.into_iter().collect();
        // A package-private top-level class can share a file named after another class.
        let declarations = TextQuery { pattern:format!(r"\b(class|interface|enum|record)\s+{top}\b"), regex:true,
            case_sensitive:true, whole_word:false, include:vec!["**/*.java".into()], exclude:vec![] };
        let found = project.search_text(&declarations,64)?;
        if found.limit_hit { return Err(Error::Invalid("项目中的同名类型过多，无法确定追踪源码。".into())); }
        paths.extend(found.matches.into_iter().map(|m| m.location.path));
        paths.insert(active.to_owned());
        let mut files = Vec::new();
        let mut sources = Vec::new();
        let mut bytes = 0;
        for path in paths {
            let source = project_source(&project,&path)?;
            bytes += source.len();
            if bytes > 5*1024*1024 { return Err(Error::Invalid("同名候选源码超过定位上限。".into())); }
            files.push(json!({"name":path.rsplit('/').next(), "source":source}));
            sources.push((path,source));
        }
        let answer = self.bridge(ctx,json!({"op":"traceLocation","files":files,"className":class,"methodName":method,"methodSignature":signature}))?;
        let matches = answer["matches"].as_array().ok_or(Error::Stale)?;
        let [hit] = matches.as_slice() else {
            return Err(Error::Invalid(if matches.is_empty() {"当前项目未找到与追踪签名匹配的 Java 源码。"} else
                {"有多个源码声明匹配该追踪签名，无法确定要打开的位置。"}.into()));
        };
        let index = hit["index"].as_u64().and_then(|n| usize::try_from(n).ok()).ok_or(Error::Stale)?;
        let (path,source) = sources.get(index).ok_or(Error::Stale)?;
        let offset = hit["offset"].as_u64().and_then(|n| u32::try_from(n).ok()).ok_or(Error::Stale)?;
        let position = openidea_plugin::text::position_utf16(source,offset).ok_or(Error::Stale)?;
        let ticket = msg["seq"].as_str().ok_or(Error::Stale)?.to_owned();
        self.trace_locations.insert(key.clone(),Location {ticket:ticket.clone(), path:path.clone(), revision:content_hash(source.as_bytes()), position});
        Ok(json!({"ticket":ticket}))
    }
}
