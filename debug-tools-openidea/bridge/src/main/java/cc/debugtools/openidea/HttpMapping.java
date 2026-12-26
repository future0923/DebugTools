package cc.debugtools.openidea;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.sun.source.tree.*;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/** Recognizes literal Spring MVC routes without loading any project classes. */
final class HttpMapping {
    private static final String SPRING = "org.springframework.web.bind.annotation.";
    private static final Map<String,String> ROUTES = Map.of(
            "GetMapping","GET", "PostMapping","POST", "PutMapping","PUT", "PatchMapping","PATCH",
            "DeleteMapping","DELETE", "RequestMapping","");
    private static final Set<String> VERBS = Set.of("GET","POST","PUT","PATCH","DELETE","HEAD","OPTIONS","TRACE");
    private static final Map<String,String> BINDINGS = Map.of(
            "PathVariable","path", "RequestParam","query", "RequestHeader","header", "RequestBody","body");

    static JsonObject describe(CompilationUnitTree unit, ClassTree owner, MethodTree method) {
        String base = "", route = null, verb = "", classVerb = "", contentType = "";
        for (boolean onClass : new boolean[]{true, false}) {
            var annotations = (onClass ? owner.getModifiers() : method.getModifiers()).getAnnotations();
            boolean found = false;
            for (var annotation : annotations) {
                String type = springType(unit, annotation);
                if (!ROUTES.containsKey(type)) continue;
                if (found) return null;
                found = true;
                var args = attributes(annotation);
                // Conditions require resolving additional values before a request can represent the mapping.
                if (Stream.of("params","headers").anyMatch(args::containsKey)) return null;
                if (args.containsKey("value") && args.containsKey("path")) return null;
                String path = literal(args.getOrDefault("path",args.get("value")), "");
                if (path == null || path.contains("${") || path.contains("#{") || path.contains("*") ||
                    path.contains("?") || path.contains("\n") || path.contains("\r")) return null;
                String mappedVerb = ROUTES.get(type);
                if (args.containsKey("method")) {
                    var value = single(args.get("method"));
                    if (value == null) return null;
                    String name = value.toString();
                    mappedVerb = name.substring(name.lastIndexOf('.') + 1);
                    if (!VERBS.contains(mappedVerb)) return null;
                }
                if (args.containsKey("consumes")) {
                    contentType = literal(args.get("consumes"), null);
                    if (contentType == null || contentType.contains("!") || contentType.contains("*")) return null;
                }
                if (onClass) { base = path; classVerb = mappedVerb; }
                else { route = path; verb = mappedVerb; }
            }
        }
        if (route == null || (!classVerb.isEmpty() && !verb.isEmpty() && !classVerb.equals(verb))) return null;
        if (verb.isEmpty()) verb = classVerb.isEmpty() ? "POST" : classVerb; // Original IDEA default for unrestricted mappings.
        var bindings = new JsonArray();
        for (var p : method.getParameters()) {
            var binding = new JsonObject();
            String name = p.getName().toString();
            binding.addProperty("param", name);
            for (var annotation : p.getModifiers().getAnnotations()) {
                String type = springType(unit, annotation);
                if (type.isEmpty()) continue;
                String kind = BINDINGS.get(type);
                if (kind == null) continue;
                if (binding.has("kind")) return null;
                var args = attributes(annotation);
                String key = literal(args.getOrDefault("name",args.get("value")), name);
                if (key == null || key.isEmpty()) return null;
                if (kind.equals("query")) {
                    String paramType = p.getType().toString();
                    boolean file = paramType.matches("(?:.*[.<])?MultipartFile(?:\\[\\]|>)?");
                    if (file || contentType.toLowerCase(java.util.Locale.ROOT).contains("multipart/form-data")) {
                        kind = "formData";
                        binding.addProperty("file",file);
                    } else if (contentType.toLowerCase(java.util.Locale.ROOT).contains("application/x-www-form-urlencoded")) {
                        kind = "urlencoded";
                    }
                }
                binding.addProperty("kind",kind); binding.addProperty("name",key);
                String fallback = literal(args.get("defaultValue"), null);
                if (args.containsKey("defaultValue") && fallback == null) return null;
                if (fallback != null) binding.addProperty("defaultValue",fallback);
                boolean required = fallback == null && (!args.containsKey("required") || !args.get("required").toString().equals("false"));
                binding.addProperty("required",required);
            }
            if (!binding.has("kind")) {
                String type = p.getType().toString();
                if (type.endsWith("ServletRequest") || type.endsWith("ServletResponse") || type.equals("Principal")) continue;
                if (!type.matches("(java\\.lang\\.)?(String|boolean|byte|short|int|long|float|double|char|Boolean|Byte|Short|Integer|Long|Float|Double|Character)")) return null;
                binding.addProperty("kind","query"); binding.addProperty("name",name);
            }
            bindings.add(binding);
        }
        var mapping = new JsonObject();
        mapping.addProperty("verb",verb);
        String path = ("/" + base + "/" + route).replaceAll("/{2,}", "/");
        if (route.isEmpty() && !base.endsWith("/") && path.length()>1) path = path.substring(0,path.length()-1);
        mapping.addProperty("path",path); mapping.addProperty("contentType",contentType);
        mapping.add("bindings",bindings);
        return mapping;
    }

    static String springType(CompilationUnitTree unit, AnnotationTree annotation) {
        String name = annotation.getAnnotationType().toString();
        if (name.contains(".")) return name.startsWith(SPRING) ? name.substring(SPRING.length()) : "";
        boolean wildcard = false;
        for (var item : unit.getImports()) {
            if (item.isStatic()) continue;
            String qualified = item.getQualifiedIdentifier().toString();
            if (qualified.endsWith("."+name)) return qualified.equals(SPRING+name) ? name : "";
            if (qualified.equals(SPRING+"*")) wildcard = true;
        }
        return wildcard ? name : "";
    }

    static Map<String,ExpressionTree> attributes(AnnotationTree annotation) {
        var result = new HashMap<String,ExpressionTree>();
        for (var arg : annotation.getArguments()) {
            if (arg instanceof AssignmentTree a) result.put(a.getVariable().toString(), a.getExpression());
            else result.put("value",arg);
        }
        return result;
    }

    private static ExpressionTree single(ExpressionTree expression) {
        if (expression instanceof NewArrayTree a) return a.getInitializers() == null || a.getInitializers().isEmpty()
                ? null : a.getInitializers().get(0);
        return expression;
    }
    private static String literal(ExpressionTree expression, String fallback) {
        if (expression == null) return fallback;
        return single(expression) instanceof LiteralTree value && value.getValue() instanceof String s ? s : null;
    }
}
