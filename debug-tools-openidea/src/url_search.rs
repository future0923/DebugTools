use super::{content_hash, project_source, DebugTools};
use openidea_plugin::{host, Error, Invocation, Position, TextQuery};
use serde_json::{json, Value};
use std::collections::{BTreeSet, VecDeque};

pub(super) struct Index {
    generation: String,
    files: VecDeque<String>,
    locations: Vec<(String,u64,Position)>,
    truncated: bool,
}

impl DebugTools {
    pub(super) fn routes(&mut self, ctx: &Invocation, root: &str, op: &str, msg: &Value) -> Result<Value, Error> {
        let project = ctx.project().ok_or(Error::Stale)?;
        let generation = msg["generation"].as_str().filter(|s| !s.is_empty() && s.len() < 150).ok_or(Error::Stale)?;
        if op == "routeIndex" {
            let query = TextQuery {
                pattern: r"@\s*(org\.springframework\.(web\.bind\.annotation\.|stereotype\.))?(RestController|Controller)\b".into(),
                regex:true, case_sensitive:true, whole_word:false,
                include:vec!["**/*.java".into()], exclude:vec![],
            };
            let matches = project.search_text(&query, 10_000)?;
            let files: BTreeSet<_> = matches.matches.into_iter().map(|m| m.location.path).collect();
            let count = files.len();
            self.route_indexes.insert(root.to_string(),Index {
                generation:generation.into(), files:files.into_iter().collect(), locations:vec![], truncated:matches.limit_hit,
            });
            return Ok(json!({"remaining":count,"limited":matches.limit_hit}));
        }
        let index = self.route_indexes.get_mut(root).filter(|i| i.generation == generation).ok_or(Error::Stale)?;
        if op == "openRoute" {
            let i = msg["index"].as_u64().and_then(|n| usize::try_from(n).ok()).ok_or(Error::Stale)?;
            let (path,hash,position) = index.locations.get(i).ok_or(Error::Stale)?;
            if content_hash(project_source(&project,path)?.as_bytes()) != *hash {
                return Err(Error::Invalid("接口源码已更新，请重新搜索。".into()));
            }
            host::open_location(path,position.line,position.character)?;
            return Ok(Value::Null);
        }
        let mut inputs = vec![];
        let mut paths = vec![];
        let mut size = 0;
        let mut unavailable = 0;
        while let Some(path) = index.files.front() {
            if inputs.len() >= 40 || size >= 400_000 { break; }
            let body = project_source(&project,path);
            let path = index.files.pop_front().unwrap();
            let Ok(body) = body else { unavailable += 1; continue; };
            size += body.len();
            let hash = content_hash(body.as_bytes());
            inputs.push(json!({"name":path.rsplit('/').next(),"source":body}));
            paths.push((path,hash));
        }
        let mut results = vec![];
        if !inputs.is_empty() {
            let result = self.bridge(ctx,json!({"op":"springRoutes","files":inputs}))?;
            let index = self.route_indexes.get_mut(root).ok_or(Error::Stale)?;
            for route in result["routes"].as_array().ok_or(Error::Stale)? {
                let file = route["file"].as_u64().and_then(|n| usize::try_from(n).ok()).ok_or(Error::Stale)?;
                let (path,hash) = paths.get(file).ok_or(Error::Stale)?;
                let offset = route["offset"].as_u64().and_then(|n| u32::try_from(n).ok()).ok_or(Error::Stale)?;
                let body = inputs[file]["source"].as_str().ok_or(Error::Stale)?;
                let pos = openidea_plugin::text::position_utf16(body,offset).ok_or(Error::Stale)?;
                results.push(json!({"index":index.locations.len(),"route":route["route"],"verb":route["verb"],
                    "owner":route["owner"],"method":route["method"],"file":path.strip_prefix(root).unwrap_or(path)}));
                index.locations.push((path.clone(),*hash,pos));
            }
        }
        let index = &self.route_indexes[root];
        Ok(json!({"remaining":index.files.len(),"limited":index.truncated,"unavailable":unavailable,"routes":results}))
    }
}
