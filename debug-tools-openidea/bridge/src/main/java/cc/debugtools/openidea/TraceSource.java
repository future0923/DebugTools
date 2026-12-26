package cc.debugtools.openidea;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.sun.source.tree.*;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreePathScanner;
import com.sun.source.util.Trees;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import javax.tools.*;

/** Compare exactly the source-shaped signature emitted by the agent's MethodTrace.genMethodSignature. */
final class TraceSource {
    private static String type(Tree tree) {
        if (tree instanceof AnnotatedTypeTree t) return type(t.getUnderlyingType());
        if (tree instanceof WildcardTree) return "?";
        if (tree instanceof MemberSelectTree t) return t.getIdentifier().toString();
        if (tree instanceof ArrayTypeTree t) return type(t.getType()) + "[]";
        if (tree instanceof ParameterizedTypeTree t)
            return type(t.getType()) + t.getTypeArguments().stream().map(TraceSource::type)
                    .collect(Collectors.joining(", ", "<", ">"));
        return JavaSource.declaredType(tree);
    }

    private static String signature(MethodTree method) {
        String arguments = method.getParameters().stream().map(p -> type(p.getType())).collect(Collectors.joining(", "));
        String exceptions = method.getThrows().stream().map(TraceSource::type).collect(Collectors.joining(", "));
        return method.getName() + "(" + arguments + "): " + type(method.getReturnType())
                + (exceptions.isEmpty() ? "" : " throws " + exceptions);
    }

    static JsonObject locate(JsonObject request) throws Exception {
        String target = request.get("className").getAsString(), method = request.get("methodName").getAsString();
        String signature = request.get("methodSignature").getAsString();
        var inputs = new ArrayList<JavaFileObject>();
        for (var item : request.getAsJsonArray("files")) {
            var file = item.getAsJsonObject();
            var uri = new URI("string",null,"/"+inputs.size()+"/"+file.get("name").getAsString(),null);
            inputs.add(new SimpleJavaFileObject(uri,JavaFileObject.Kind.SOURCE) {
                public CharSequence getCharContent(boolean ignoreEncodingErrors) { return file.get("source").getAsString(); }
            });
        }
        var matches = new JsonArray();
        var compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) throw new IllegalStateException("请选择完整的 JDK 17 或更高版本");
        try (var manager = compiler.getStandardFileManager(null,null,null)) {
            var task = (JavacTask)compiler.getTask(null,manager,ignored -> {},List.of("-proc:none"),null,inputs);
            var positions = Trees.instance(task).getSourcePositions();
            for (var unit : task.parse()) {
                var path = unit.getSourceFile().toUri().getPath();
                int index = Integer.parseInt(path.split("/",3)[1]);
                String pkg = unit.getPackageName() == null ? "" : unit.getPackageName()+".";
                String source = unit.getSourceFile().getCharContent(true).toString();
                new TreePathScanner<Void,String>() {
                    public Void visitClass(ClassTree node, String owner) {
                        if (node.getSimpleName().length() == 0) return null;
                        return super.visitClass(node,owner == null ? pkg+node.getSimpleName() : owner+"$"+node.getSimpleName());
                    }
                    public Void visitMethod(MethodTree node, String owner) {
                        if (!target.equals(owner) || !method.contentEquals(node.getName()) || node.getReturnType() == null
                                || !signature.equals(signature(node))) return null;
                        int offset = (int)positions.getEndPosition(unit,node.getReturnType());
                        if (offset < 0) return null;
                        // Skip trivia between the return type and the method name.
                        var name = java.util.regex.Pattern.compile("(?:\\s+|/\\*.*?\\*/|//[^\\n]*(?:\\n|$))*"
                                +java.util.regex.Pattern.quote(method)+"(?=\\s*\\()",java.util.regex.Pattern.DOTALL)
                                .matcher(source).region(offset,source.length());
                        if (name.lookingAt()) offset = name.end()-method.length();
                        var match = new JsonObject();
                        match.addProperty("index",index); match.addProperty("offset",offset); matches.add(match);
                        return null;
                    }
                }.scan(unit,null);
            }
        }
        var result = new JsonObject(); result.add("matches",matches); return result;
    }
}
