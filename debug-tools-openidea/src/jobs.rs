use super::*;

pub(super) type ViewKey = (String, String);
pub(super) type ResultKey = (String, String, String);

pub(super) struct InvokeJob {
    pub id: u64,
    pub child: host::Child,
    pub owner: ResultKey,
    pub target: Value,
    // The bridge writes complete SSE frames followed by a single final JSON value without a newline.
    tail: String,
}

/// Supplying stream options selects lossless pipes in the host. Without options older hosts keep only the tail.
pub(super) fn start_bridge(command: &host::Command, project: Option<&host::Project>, input: &str) -> Result<host::Child, Error> {
    let options = host::ProcessOptions { max_output_bytes: None, buffer_bytes: Some(256 * 1024) };
    let child = host::start_stream(command, project, Some(options))?;
    let mut remaining = input;
    while !remaining.is_empty() {
        let mut end = remaining.len().min(512 * 1024);
        while !remaining.is_char_boundary(end) { end -= 1; }
        child.write(&remaining[..end])?;
        remaining = &remaining[end..];
    }
    child.close_stdin()?;
    Ok(child)
}

impl InvokeJob {
    pub fn new(id: u64, child: host::Child, owner: ResultKey, target: Value) -> Self {
        Self { id, child, owner, target, tail: String::new() }
    }

    fn observe(&mut self, text: &str) {
        if let Some((_, end)) = text.rsplit_once('\n') {
            self.tail.clear();
            self.tail.push_str(end);
        } else {
            self.tail.push_str(text);
        }
    }

    fn owned_result(&self) -> Option<Value> {
        let packet: Value = serde_json::from_str(&self.tail).ok()?;
        if !["offsetPath", "traceOffsetPath"].iter().any(|k| packet[k].as_str().is_some_and(|s| !s.is_empty())) {
            return None;
        }
        let mut owned = self.target.clone();
        owned["op"] = json!("releaseResult");
        owned["offsetPath"] = packet["offsetPath"].clone();
        owned["traceOffsetPath"] = packet["traceOffsetPath"].clone();
        Some(owned)
    }
}

pub(super) struct HttpJob {
    id: u64,
    child: host::Child,
    stdout: String,
    stderr: String,
}

impl DebugTools {
    pub(super) fn start_http(&mut self, ctx: &Invocation, key: &ViewKey, tab: &str, request: &Value) -> Result<Value, Error> {
        if self.http_jobs.contains_key(key) || self.jobs.contains_key(key) {
            return Err(Error::Invalid("此窗口正在执行请求".into()));
        }
        let input = json!({"op":"controllerHttp","request":request}).to_string();
        if input.len() > 7 * 1024 * 1024 { return Err(Error::Invalid("HTTP 请求超过 OpenIDEA 的消息上限".into())); }
        let owner = (key.0.clone(),key.1.clone(),tab.into());
        self.release_owned(ctx.project().as_ref(), &owner);
        let command = host::Command::new("java").args(self.bridge_args()?);
        let child = start_bridge(&command, ctx.project().as_ref(), &input)?;
        self.next_job += 1;
        self.http_jobs.insert(key.clone(), HttpJob {id:self.next_job,child,stdout:String::new(),stderr:String::new()});
        Ok(json!({"job":self.next_job}))
    }

    pub(super) fn read_http(&mut self, key: &ViewKey, id: Option<u64>, cancel: bool) -> Result<Value, Error> {
        let job = self.http_jobs.get_mut(key).ok_or(Error::Stale)?;
        if Some(job.id) != id { return Err(Error::Stale); }
        if cancel { self.http_jobs.remove(key); return Ok(Value::Null); }
        let chunk = match job.child.poll(256 * 1024) {
            Ok(chunk) => chunk,
            Err(e) => { self.http_jobs.remove(key); return Err(e); }
        };
        job.stdout.push_str(&chunk.stdout);
        job.stderr.push_str(&chunk.stderr);
        if job.stdout.len() > 7 * 1024 * 1024 || job.stderr.len() > 64 * 1024 {
            self.http_jobs.remove(key);
            return Err(Error::Invalid("HTTP 响应超过 OpenIDEA 的消息上限".into()));
        }
        let Some(status) = chunk.status else { return Ok(json!({"done":false})); };
        let job = self.http_jobs.remove(key).unwrap();
        if status != 0 { return Err(Error::Failed(job.stderr.trim().to_owned())); }
        let result: Value = serde_json::from_str(&job.stdout).map_err(|_| Error::Failed("HTTP 响应传输不完整".into()))?;
        Ok(json!({"done":true,"response":result}))
    }

    pub(super) fn read_invocation(&mut self, key: &ViewKey, id: Option<u64>) -> Result<Value, Error> {
        let job = self.jobs.get_mut(key).ok_or(Error::Stale)?;
        if Some(job.id) != id { return Err(Error::Stale); }
        let chunk = job.child.poll(128 * 1024)?;
        job.observe(&chunk.stdout);
        if chunk.status.is_some() {
            let job = self.jobs.remove(key).unwrap();
            self.track_result(job);
        }
        Ok(json!({"stdout":chunk.stdout,"stderr":chunk.stderr,"status":chunk.status}))
    }

    fn track_result(&mut self, job: InvokeJob) {
        if let Some(result) = job.owned_result() {
            self.results.entry(job.owner).or_default().push(result);
        }
    }

    pub(super) fn stop_jobs(&mut self, key: &ViewKey, project: Option<&host::Project>) {
        self.http_jobs.remove(key);
        if let Some(mut job) = self.jobs.remove(key) {
            // A completed result may already be waiting in stdout when its webview closes.
            while let Ok(chunk) = job.child.poll(512 * 1024) {
                job.observe(&chunk.stdout);
                if chunk.status.is_some() || chunk.stdout.is_empty() { break; }
            }
            let owner = job.owner.clone();
            self.track_result(job);
            self.release_owned(project, &owner);
        }
    }

    pub(super) fn release_owned(&mut self, project: Option<&host::Project>, owner: &ResultKey) {
        let Some(results) = self.results.remove(owner) else { return; };
        let Some(project) = project else { self.results.insert(owner.clone(), results); return; };
        let args = self.bridge_args();
        let mut pending = Vec::new();
        for result in results {
            let ok = args.as_ref().ok().and_then(|args| project.run_process("java", args, Some(&result.to_string())).ok())
                .is_some_and(|out| out.status == Some(0));
            if !ok { pending.push(result); }
        }
        if !pending.is_empty() { self.results.insert(owner.clone(), pending); }
    }

    pub(super) fn release_view(&mut self, key: &ViewKey, project: Option<&host::Project>) {
        let owners: Vec<_> = self.results.keys().filter(|(root,view,_)| root == &key.0 && view == &key.1).cloned().collect();
        for owner in owners { self.release_owned(project, &owner); }
    }
}
