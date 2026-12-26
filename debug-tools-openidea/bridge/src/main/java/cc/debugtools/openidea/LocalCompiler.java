package cc.debugtools.openidea;

import com.google.gson.JsonObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import javax.tools.*;

/** Compiles editor buffers as a single unit, retaining every generated class in memory. */
final class LocalCompiler {
    static JsonObject compile(JsonObject sources, Collection<Path> classPath, String targetVersion) throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) throw new IllegalArgumentException("本地编译需要完整 JDK");
        String release = targetVersion.replaceFirst("^1\\.", "").split("[^0-9]", 2)[0];
        var diagnostics = new DiagnosticCollector<JavaFileObject>();
        var outputs = new LinkedHashMap<String, ByteArrayOutputStream>();
        try (StandardJavaFileManager standard = compiler.getStandardFileManager(diagnostics, Locale.getDefault(), StandardCharsets.UTF_8)) {
            standard.setLocationFromPaths(StandardLocation.CLASS_PATH, classPath);
            standard.setLocationFromPaths(StandardLocation.SOURCE_PATH, List.of());
            standard.setLocationFromPaths(StandardLocation.ANNOTATION_PROCESSOR_PATH, List.of());
            var manager = new ForwardingJavaFileManager<>(standard) {
                @Override
                public JavaFileObject getJavaFileForOutput(Location location, String name, JavaFileObject.Kind kind,
                                                           FileObject sibling) {
                    return new SimpleJavaFileObject(fileUri(name, kind), kind) {
                        public OutputStream openOutputStream() {
                            var bytes = new ByteArrayOutputStream();
                            outputs.put(name, bytes);
                            return bytes;
                        }
                    };
                }
            };
            var units = new ArrayList<JavaFileObject>();
            for (var entry : sources.entrySet()) {
                String source = entry.getValue().getAsString();
                units.add(new SimpleJavaFileObject(fileUri(entry.getKey(), JavaFileObject.Kind.SOURCE), JavaFileObject.Kind.SOURCE) {
                    public CharSequence getCharContent(boolean ignore) { return source; }
                });
            }
            var options = List.of("-g", "-parameters", "-proc:none", "-implicit:none", "--release", release);
            if (!compiler.getTask(null, manager, diagnostics, options, null, units).call()) {
                var errors = new StringBuilder("本地编译失败");
                for (var diagnostic : diagnostics.getDiagnostics()) {
                    if (diagnostic.getKind() != Diagnostic.Kind.ERROR) continue;
                    errors.append("\n");
                    if (diagnostic.getSource() != null) {
                        errors.append(diagnostic.getSource().getName()).append(':').append(diagnostic.getLineNumber())
                              .append(':').append(diagnostic.getColumnNumber()).append(' ');
                    }
                    errors.append(diagnostic.getMessage(Locale.getDefault()));
                }
                throw new IllegalArgumentException(errors.toString());
            }
        }
        var result = new JsonObject();
        outputs.forEach((name, bytes) -> result.addProperty(name, Base64.getEncoder().encodeToString(bytes.toByteArray())));
        return result;
    }

    private static URI fileUri(String name, JavaFileObject.Kind kind) {
        return URI.create("mem:///" + name.replace('.', '/') + kind.extension);
    }
}
