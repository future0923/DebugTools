package cc.debugtools.openidea;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.sun.source.tree.*;
import com.sun.source.util.*;
import javax.tools.*;
import java.net.URI;
import java.util.List;

/** Parse the editor buffer. A project build and annotation processing are unnecessary. */
final class JavaSource {
    /** Keep Java identifiers readable; javac's tree printer escapes Unicode names. */
    static String declaredType(Tree type) {
        if (type instanceof IdentifierTree id) return id.getName().toString();
        if (type instanceof MemberSelectTree select)
            return declaredType(select.getExpression()) + "." + select.getIdentifier();
        if (type instanceof ArrayTypeTree array) return declaredType(array.getType()) + "[]";
        if (type instanceof ParameterizedTypeTree generic)
            return declaredType(generic.getType()) + generic.getTypeArguments().stream().map(JavaSource::declaredType)
                    .collect(java.util.stream.Collectors.joining(", ", "<", ">"));
        if (type instanceof WildcardTree wildcard && wildcard.getBound() != null)
            return (type.getKind() == Tree.Kind.EXTENDS_WILDCARD ? "? extends " : "? super ") + declaredType(wildcard.getBound());
        return type.toString();
    }

    private static boolean isPublisher(CompilationUnitTree unit, Tree type) {
        if (type instanceof ParameterizedTypeTree generic) type = generic.getType();
        String name = declaredType(type);
        var publishers = java.util.Set.of("reactor.core.publisher.Flux", "reactor.core.publisher.Mono",
                "org.reactivestreams.Publisher", "java.util.concurrent.Flow.Publisher");
        if (publishers.contains(name)) return true;
        int dot = name.indexOf('.');
        String first = dot < 0 ? name : name.substring(0,dot);
        String tail = dot < 0 ? "" : name.substring(dot);
        String packageName = unit.getPackageName() == null ? "" : unit.getPackageName().toString();
        if (publishers.contains(packageName + "." + name)) return true;
        for (var item : unit.getImports()) {
            String imported = item.getQualifiedIdentifier().toString();
            if (imported.endsWith("." + first)) return publishers.contains(imported + tail);
        }
        for (var item : unit.getImports()) {
            String imported = item.getQualifiedIdentifier().toString();
            if (imported.endsWith(".*") && publishers.contains(imported.substring(0,imported.length()-1) + name)) return true;
        }
        return false;
    }

    static JsonObject describe(String name, String source, int offset, boolean method) throws Exception {
        return describe(name,source,offset,method,new JsonArray());
    }

    static SimpleJavaFileObject input(String name, String source) throws Exception {
        return new SimpleJavaFileObject(new URI("string", null, "/" + name, null), JavaFileObject.Kind.SOURCE) {
            public CharSequence getCharContent(boolean ignore) { return source; }
        };
    }

    static JsonObject describe(String name,String source,int offset,boolean method,JsonArray dependencies) throws Exception {
        var compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) throw new IllegalStateException("请选择完整的 JDK 17 或更高版本");
        var inputs = new java.util.ArrayList<JavaFileObject>();
        inputs.add(input(name,source));
        if (method && dependencies != null) for (var element : dependencies) {
            var dependency = element.getAsJsonObject();
            inputs.add(input(dependency.get("name").getAsString(),dependency.get("source").getAsString()));
        }
        try (var files = compiler.getStandardFileManager(null, null, null)) {
            var task = (JavacTask) compiler.getTask(null, files, ignored -> {}, List.of("-proc:none"), null, inputs);
            var units = new java.util.ArrayList<CompilationUnitTree>();
            task.parse().forEach(units::add);
            var unit = units.get(0);
            String pkg = unit.getPackageName() == null ? "" : unit.getPackageName() + ".";
            String top = name.substring(0, name.length() - 5);
            var result = new JsonObject();
            if (!method) {
                boolean declared = unit.getTypeDecls().stream().anyMatch(t -> t instanceof ClassTree c && c.getSimpleName().contentEquals(top));
                if (!declared) throw new IllegalArgumentException("当前文件需要包含与文件同名的顶层类型");
                result.addProperty("className", pkg + top);
                return result;
            }
            var examples = new JavaExamples(task,units);
            var positions = Trees.instance(task).getSourcePositions();
            new TreePathScanner<Void, String>() {
                public Void visitClass(ClassTree node, String owner) {
                    if (node.getSimpleName().length() == 0) return null;
                    Tree parent = getCurrentPath().getParentPath().getLeaf();
                    if (!(parent instanceof ClassTree || parent instanceof CompilationUnitTree)) return null;
                    return super.visitClass(node, owner == null ? pkg + node.getSimpleName() : owner + "$" + node.getSimpleName());
                }
                public Void visitMethod(MethodTree node, String owner) {
                    long start = positions.getStartPosition(unit, node), end = positions.getEndPosition(unit, node);
                    if (start <= offset && offset < end && node.getReturnType() != null) {
                        // Local and anonymous classes have compiler-assigned binary names.
                        boolean[] local = {false};
                        new TreeScanner<Void, Void>() {
                            public Void visitClass(ClassTree c, Void ignored) {
                                if (positions.getStartPosition(unit,c) <= offset && offset < positions.getEndPosition(unit,c)) local[0] = true;
                                return null;
                            }
                        }.scan(node.getBody(), null);
                        if (local[0]) return null;
                        result.addProperty("className", owner);
                        result.addProperty("method", node.getName().toString());
                        result.addProperty("returnType", declaredType(node.getReturnType()));
                        result.addProperty("streaming", isPublisher(unit, node.getReturnType()));
                        examples.annotate(result, owner, node, getCurrentPath());
                        var params = new JsonArray();
                        for (var p : node.getParameters()) {
                            var param = new JsonObject();
                            param.addProperty("name", p.getName().toString());
                            param.addProperty("type", p.getType().toString());
                            params.add(param);
                        }
                        result.add("parameters", params);
                        var http = HttpMapping.describe(unit, (ClassTree) getCurrentPath().getParentPath().getLeaf(), node);
                        if (http != null) result.add("http",http);
                    }
                    return null;
                }
            }.scan(unit, null);
            if (!result.has("method")) throw new IllegalArgumentException("请将光标放在一个具名类的普通 Java 方法内");
            return result;
        }
    }
}
