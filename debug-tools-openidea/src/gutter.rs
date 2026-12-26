use super::DebugTools;
use openidea_plugin::language_features::{Document, GutterAction, LanguageFeatures};
use openidea_plugin::Error;
use serde_json::{json, Value};

#[derive(Clone, Copy, Default)]
struct Token<'a> {
    text: &'a str,
    line: u32,
    offset: usize,
}

fn ident(c: char) -> bool {
    c.is_alphanumeric() || c == '_' || c == '$'
}

fn quoted_len(s: &str, delimiter: &str) -> usize {
    let mut i = delimiter.len();
    while i < s.len() {
        if s[i..].starts_with(delimiter) { return i + delimiter.len(); }
        let escaped = s.as_bytes()[i] == b'\\';
        i += s[i..].chars().next().unwrap().len_utf8();
        if escaped && i < s.len() { i += s[i..].chars().next().unwrap().len_utf8(); }
    }
    i
}

// The provider receives unsaved text. Its hot path uses no Java process or project-wide index.
fn tokens(mut s: &str) -> impl Iterator<Item = Token<'_>> {
    let (mut line, mut offset) = (0, 0);
    std::iter::from_fn(move || loop {
        let c = s.chars().next()?;
        let (len, skip) = if s.starts_with("//") {
            (s.find(['\n', '\r']).unwrap_or(s.len()), true)
        } else if s.starts_with("/*") {
            (s[2..].find("*/").map_or(s.len(), |i| i + 4), true)
        } else if s.starts_with("\"\"\"") {
            (quoted_len(s, "\"\"\""), true)
        } else if c == '"' || c == '\'' {
            (quoted_len(s, &s[..1]), true)
        } else if c.is_whitespace() {
            (s.find(|c: char| !c.is_whitespace()).unwrap_or(s.len()), true)
        } else if ident(c) {
            (s.find(|c| !ident(c)).unwrap_or(s.len()), false)
        } else {
            (c.len_utf8(), false)
        };
        let (text, tail) = s.split_at(len);
        let token = Token { text, line, offset };
        offset += text.encode_utf16().count();
        line += text.bytes().filter(|b| *b == b'\n').count() as u32;
        s = tail;
        if !skip { return Some(token); }
    })
}

/// Project symbol results need the source package and enclosing types for Class<?> values.
pub(super) fn declared_types(source: &str) -> Vec<String> {
    let mut package = String::new();
    let mut names = Vec::new();
    let mut scopes: Vec<Option<String>> = Vec::new();
    let mut iter = tokens(source).peekable();
    let mut pending: Option<String> = None;
    let mut previous = "";
    let mut parens = 0usize;
    while let Some(token) = iter.next() {
        match token.text {
            "package" if scopes.is_empty() => {
                for part in iter.by_ref().take_while(|p| p.text != ";") { package.push_str(part.text); }
            }
            "class" | "interface" | "record" | "enum" if previous != "." && parens == 0 &&
                scopes.last().is_none_or(|scope| scope.is_some()) => {
                if let Some(name) = iter.peek().filter(|t| t.text.chars().all(ident)) {
                    let owner = scopes.last().and_then(|s| s.as_deref()).unwrap_or(&package);
                    pending = Some(if owner.is_empty() { name.text.to_owned() } else { format!("{owner}.{}", name.text) });
                }
            }
            "(" => parens += 1,
            ")" => parens = parens.saturating_sub(1),
            "{" if parens == 0 => {
                if let Some(name) = &pending { names.push(name.clone()); }
                scopes.push(pending.take());
            }
            "}" if parens == 0 => { scopes.pop(); }
            ";" if parens == 0 => { pending = None; }
            _ => {}
        }
        previous = token.text;
    }
    names
}

impl LanguageFeatures for DebugTools {
    fn gutter_actions(&mut self, doc: &Document) -> Vec<GutterAction> {
        if openidea_plugin::host::setting_bool("lineMarkerVisible") == Some(false) {
            return Vec::new();
        }
        let mut actions = Vec::new();
        let mut package = String::new();
        let mut reading_package = false;
        // None is an executable block or initializer, Some is a named top-level/member type.
        let mut scopes: Vec<Option<String>> = Vec::new();
        let (mut last, mut before) = (Token::default(), Token::default());
        let mut type_name = None;
        let mut parens: usize = 0;
        let mut initializer = false;
        for t in tokens(&doc.text) {
            let owner = scopes.last().and_then(Option::as_deref);
            if reading_package {
                if t.text == ";" { reading_package = false; } else { package.push_str(t.text); }
            } else if t.text == "package" {
                reading_package = true;
            } else if (scopes.is_empty() || owner.is_some()) && !initializer && parens == 0
                && matches!(last.text, "class" | "interface" | "record" | "enum")
                && before.text != "." && t.text.chars().next().is_some_and(ident)
            {
                type_name = Some(t.text);
            }

            match t.text {
                "(" => {
                    if let Some(owner) = owner.filter(|_| parens == 0 && !initializer && type_name.is_none()) {
                        let named = last.text.chars().next().is_some_and(ident);
                        let return_type = before.text.chars().next().is_some_and(ident) || matches!(before.text, ">" | "]");
                        let constructor = owner.rsplit(['.', '$']).next() == Some(last.text);
                        if named && return_type && !constructor && before.text != "new" {
                            actions.push(GutterAction {
                                line: last.line, icon: Some("web/request_full.svg".into()), command: "invoke".into(),
                                tooltip: "快速调试".into(),
                                argument: Some(json!({"path":doc.path, "version":doc.version, "offset":last.offset,
                                    "class":owner, "method":last.text}).to_string()),
                            });
                        }
                    }
                    parens += 1;
                }
                ")" => parens = parens.saturating_sub(1),
                "{" if parens == 0 => {
                    let class = type_name.take().map(|name| match owner {
                        Some(outer) => format!("{outer}${name}"),
                        None if !package.is_empty() => format!("{package}.{name}"),
                        None => name.to_owned(),
                    });
                    scopes.push(class);
                    initializer = false;
                }
                "}" if parens == 0 => { scopes.pop(); initializer = false; }
                "=" if parens == 0 => initializer = true,
                ";" if parens == 0 => { initializer = false; type_name = None; }
                _ => {}
            }
            before = last;
            last = t;
        }
        actions
    }
}

pub(super) struct Target {
    pub offset: usize,
    method: String,
    class: String,
}

impl Target {
    pub fn decode(raw: &str, path: &str, version: u64) -> Result<Self, Error> {
        let value: Value = serde_json::from_str(raw).map_err(|_| Error::Invalid("方法行标参数无效".into()))?;
        if value["path"].as_str() != Some(path) || value["version"].as_u64() != Some(version) {
            return Err(Error::Stale);
        }
        let field = |name: &str| value[name].as_str().map(str::to_owned).ok_or(Error::Stale);
        let offset = value["offset"].as_u64().and_then(|n| usize::try_from(n).ok()).ok_or(Error::Stale)?;
        Ok(Self { offset, method: field("method")?, class: field("class")? })
    }

    pub fn check(&self, described: &Value) -> Result<(), Error> {
        if described["className"] != self.class || described["method"] != self.method { return Err(Error::Stale); }
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn anchors_real_methods_in_named_types_using_utf16() {
        let text = r#"package demo;
class Outer {
    // emoji 😀 bogus()
    @Deprecated public String
    greet(String value) { String s = "void fake() {"; return value.trim(); }
    String multiline = """
      int ghost() {
      """;
    String field = build("not a method");
    Outer() {}
    class Nested { /* void nope() {} */ int second() {return 2;} }
    java.util.List<String> third() { class Local { int inner() { return 3; } } return null; }
}
"#;
        let doc = Document {path:"/Outer.java".into(), language:"java".into(), version:4, text:text.into()};
        let host = openidea_plugin::mock::MockHost::install();
        let actions = DebugTools::default().gutter_actions(&doc);
        assert_eq!(actions.len(), 3);
        host.set_setting("lineMarkerVisible", "false");
        assert!(DebugTools::default().gutter_actions(&doc).is_empty());
        for ((name, class, line), action) in [
            ("greet","demo.Outer",4),("second","demo.Outer$Nested",10),("third","demo.Outer",11),
        ].into_iter().zip(actions) {
            assert_eq!(action.icon.as_deref(), Some("web/request_full.svg"));
            assert_eq!(action.tooltip, "快速调试");
            assert_eq!(action.command, "invoke");
            let raw = action.argument.unwrap();
            let target = Target::decode(&raw, &doc.path, doc.version).unwrap();
            assert_eq!(target.offset, text[..text.find(&format!("{name}(")).unwrap()].encode_utf16().count());
            assert_eq!(action.line, line);
            target.check(&json!({"className":class, "method":name})).unwrap();
            assert!(target.check(&json!({"className":"other.Class", "method":name})).is_err());
            assert!(Target::decode(&raw, &doc.path, 5).is_err());
        }
    }
}
