package cc.debugtools.openidea;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.sun.source.tree.*;
import com.sun.source.util.JavacTask;
import com.sun.source.util.Trees;
import javax.tools.JavaFileObject;
import javax.tools.ToolProvider;
import java.util.*;

final class SpringRoutes {
    private record Mapping(List<String> paths, List<String> verbs) {}
    private static final Set<String> VERBS = Set.of("GET","POST","PUT","PATCH","DELETE","HEAD","OPTIONS","TRACE");
    private static final Mapping ROOT = new Mapping(List.of(""),List.of("ANY"));

    static JsonObject collect(JsonArray files) throws Exception {
        var compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) throw new IllegalStateException("请选择完整 JDK 17 或更高版本");
        var inputs = new ArrayList<JavaFileObject>();
        for (int i = 0; i < files.size(); i++) {
            var file = files.get(i).getAsJsonObject();
            inputs.add(JavaSource.input(i + "/" + file.get("name").getAsString(),file.get("source").getAsString()));
        }
        var routes = new JsonArray();
        try (var manager = compiler.getStandardFileManager(null,null,null)) {
            var task = (JavacTask)compiler.getTask(null,manager,ignored -> {},List.of("-proc:none"),null,inputs);
            for (var unit : task.parse()) {
                int file = Integer.parseInt(unit.getSourceFile().toUri().getPath().split("/")[1]);
                for (var tree : unit.getTypeDecls()) if (tree instanceof ClassTree c)
                    collectClass(c, "", unit, file, task, routes, files.get(file).getAsJsonObject().get("source").getAsString());
            }
        }
        var result = new JsonObject();
        result.add("routes",routes);
        return result;
    }

    private static void collectClass(ClassTree owner, String outer, CompilationUnitTree unit, int file, JavacTask task, JsonArray routes, String source) {
        String name = outer + owner.getSimpleName();
        boolean controller = owner.getModifiers().getAnnotations().stream().anyMatch(a -> {
            if (HttpMapping.springType(unit,a).equals("RestController")) return true;
            String type = a.getAnnotationType().toString();
            return type.equals("org.springframework.stereotype.Controller") || (type.equals("Controller") &&
                    unit.getImports().stream().anyMatch(i -> Set.of("org.springframework.stereotype.*","org.springframework.stereotype.Controller")
                            .contains(i.getQualifiedIdentifier().toString())));
        });
        var constants = new HashMap<String,String>();
        for (var member : owner.getMembers()) if (member instanceof VariableTree variable &&
                variable.getModifiers().getFlags().contains(javax.lang.model.element.Modifier.FINAL) &&
                variable.getInitializer() instanceof LiteralTree literal && literal.getValue() instanceof String value)
            constants.put(variable.getName().toString(),value);
        Mapping base = mapping(owner.getModifiers(),unit,constants);
        if (base == null) base = ROOT;
        for (var member : owner.getMembers()) {
            if (member instanceof ClassTree child) collectClass(child,name+".",unit,file,task,routes,source);
            if (!controller || !(member instanceof MethodTree method) || method.getReturnType() == null) continue;
            var mapped = mapping(method.getModifiers(),unit,constants);
            if (mapped == null) continue;
            List<String> verbs = mapped.verbs.contains("ANY") ? base.verbs : mapped.verbs;
            var positions = Trees.instance(task).getSourcePositions();
            long offset = positions.getStartPosition(unit, method.getReturnType());
            if (offset < 0) continue;
            int end = (int)positions.getEndPosition(unit,method.getReturnType());
            if (end >= 0 && end <= source.length()) {
                int token = skipTrivia(source,end);
                if (source.startsWith(method.getName().toString(),token)) offset = token;
            }
            for (String prefix : base.paths) for (String suffix : mapped.paths) for (String verb : verbs) {
                var row = new JsonObject();
                row.addProperty("file",file);
                row.addProperty("offset",offset);
                row.addProperty("verb",verb);
                row.addProperty("route",("/"+prefix+(suffix.isEmpty()?"":"/"+suffix)).replaceAll("/{2,}","/"));
                row.addProperty("owner",name);
                row.addProperty("method",method.getName().toString());
                routes.add(row);
            }
        }
    }

    private static int skipTrivia(String text, int at) {
        while (at < text.length()) {
            if (Character.isWhitespace(text.charAt(at))) at++;
            else if (text.startsWith("/*",at)) {
                int end = text.indexOf("*/",at+2);
                if (end < 0) break;
                at = end+2;
            } else if (text.startsWith("//",at)) {
                while (at < text.length() && text.charAt(at) != '\n' && text.charAt(at) != '\r') at++;
            } else break;
        }
        return at;
    }

    private static Mapping mapping(ModifiersTree mods, CompilationUnitTree unit, Map<String,String> constants) {
        for (var a : mods.getAnnotations()) {
            String type = HttpMapping.springType(unit,a);
            if (!Set.of("GetMapping","PostMapping","PutMapping","PatchMapping","DeleteMapping","RequestMapping").contains(type)) continue;
            var args = HttpMapping.attributes(a);
            var paths = new ArrayList<String>();
            var pathExpression = args.getOrDefault("path",args.get("value"));
            if (pathExpression == null) paths.add("");
            else for (var expression : elements(pathExpression)) {
                String value = literal(expression,constants);
                if (value != null) paths.add(value);
            }
            var verbs = new ArrayList<String>();
            if (!type.equals("RequestMapping")) verbs.add(type.substring(0,type.length()-7).toUpperCase(Locale.ROOT));
            else if (args.containsKey("method")) {
                for (var expression : elements(args.get("method"))) {
                    String value = expression.toString();
                    String verb = value.substring(value.lastIndexOf('.')+1);
                    if (VERBS.contains(verb)) verbs.add(verb);
                }
            } else verbs.add("ANY");
            return new Mapping(paths,verbs);
        }
        return null;
    }

    private static String literal(ExpressionTree expression, Map<String,String> constants) {
        if (expression instanceof LiteralTree literal && literal.getValue() instanceof String s) return s;
        if (expression instanceof IdentifierTree identifier) return constants.get(identifier.getName().toString());
        if (expression instanceof BinaryTree b && b.getKind() == Tree.Kind.PLUS) {
            String l = literal(b.getLeftOperand(),constants), r = literal(b.getRightOperand(),constants);
            return l == null || r == null ? null : l+r;
        }
        return null;
    }

    private static List<? extends ExpressionTree> elements(ExpressionTree expression) {
        return expression instanceof NewArrayTree a ? a.getInitializers() : List.of(expression);
    }
}
