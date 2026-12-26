package cc.debugtools.openidea;

import com.google.gson.*;
import com.sun.source.doctree.*;
import com.sun.source.tree.*;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.util.*;
import javax.lang.model.element.Modifier;
import java.util.*;

/** Builds editable examples from source declarations without loading project classes. */
final class JavaExamples {
    private static final Set<String> NUMBERS = Set.of("byte","Byte","short","Short","int","Integer","long","Long","float","Float","double","Double","BigInteger","BigDecimal","Number");
    private static final Set<String> STRINGS = Set.of("String","char","Character","CharSequence","StringBuilder","UUID","URI","URL","Locale","LocalDate","LocalTime","LocalDateTime","OffsetDateTime","ZonedDateTime","Instant","Date");
    private static final Set<String> LISTS = Set.of("Collection","List","Set","Iterable","ArrayList","LinkedList","Queue","Deque","HashSet","LinkedHashSet","TreeSet","SortedSet");
    private static final Set<String> MAPS = Set.of("Map","HashMap","TreeMap","SortedMap","LinkedHashMap","ConcurrentMap","ConcurrentHashMap");
    private final Map<String, Decl> types = new HashMap<>();
    private final Set<String> missing = new LinkedHashSet<>();
    private final JsonObject comments = new JsonObject();
    private final JsonObject fieldSchema = new JsonObject();
    private final Map<String,String> activePaths = new HashMap<>();
    private final Map<String,String> objectSchemas = new HashMap<>();
    private final java.time.LocalDateTime now = java.time.LocalDateTime.now();
    private static final java.time.format.DateTimeFormatter TIMESTAMP =
            java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private int budget;
    private final DocTrees docs;
    private record Decl(String name, ClassTree tree, TreePath path) {}
    private record Ref(Tree type, Decl owner, Map<String, Ref> bindings) {
        Ref child(Tree t) { return new Ref(t, owner, bindings); }
    }
    private record Field(VariableTree tree, Decl owner, Ref type) {}
    private enum Mode { SIMPLE, CURRENT, ALL }

    JavaExamples(JavacTask task, List<CompilationUnitTree> units) {
        docs = DocTrees.instance(task);
        for (CompilationUnitTree unit : units) {
            String pkg = unit.getPackageName() == null ? "" : unit.getPackageName().toString();
            for (Tree item : unit.getTypeDecls()) {
                if (item instanceof ClassTree clazz) index(clazz, new TreePath(new TreePath(unit), clazz), pkg);
            }
        }
    }

    private void index(ClassTree tree, TreePath path, String prefix) {
        String name = prefix.isEmpty() ? tree.getSimpleName().toString() : prefix + "." + tree.getSimpleName();
        types.putIfAbsent(name, new Decl(name,tree,path));
        for (Tree child : tree.getMembers()) if (child instanceof ClassTree nested)
            index(nested, new TreePath(path,nested), name);
    }

    void annotate(JsonObject out, String className, MethodTree method, TreePath path) {
        Decl owner = types.get(className.replace('$','.'));
        if (owner == null) return;
        var examples = new JsonObject();
        var paramDocs = paramDocs(docs.getDocCommentTree(path));
        for (Mode mode : Mode.values()) {
            var args = new JsonObject(); budget = 450;
            int remaining = method.getParameters().size();
            for (VariableTree param : method.getParameters()) {
                String name = param.getName().toString();
                String comment = paramDocs.getOrDefault(name, "");
                if (!comment.isBlank()) comments.addProperty(name, comment);
                Ref type = new Ref(param.getType(),owner,Map.of());
                var item = new JsonObject();
                item.addProperty("type",kind(type));
                String pathName = name + "/content";
                int reserved = reserveSiblings(--remaining);
                item.add("content", value(type, mode, 0, new HashSet<>(), pathName, owner, comment));
                budget += reserved;
                if (mode == Mode.ALL && fieldSchema.has(pathName)) fieldSchema.add(name, fieldSchema.get(pathName));
                args.add(name,item);
            }
            examples.add(mode.name().toLowerCase(Locale.ROOT),args);
        }
        out.add("examples", examples);
        out.add("comments", comments);
        out.add("fieldSchema", fieldSchema);
        var names = new JsonArray(); missing.stream().limit(32).forEach(names::add);
        out.add("missingTypes", names);
    }

    private Map<String,String> paramDocs(DocCommentTree doc) {
        Map<String,String> result = new HashMap<>();
        if (doc != null) for (DocTree tag : doc.getBlockTags()) {
            if (tag instanceof ParamTree param && !param.isTypeParameter())
                result.put(param.getName().toString(), display(param.getDescription()));
        }
        return result;
    }

    private String display(List<? extends DocTree> parts) {
        // javac's DocTree.toString() escapes non-ASCII text. Read the parsed Javadoc
        // content, preserving literal backslashes without a second round of unescaping.
        StringBuilder text = new StringBuilder();
        new DocTreeScanner<Void, Void>() {
            @Override public Void visitText(TextTree node, Void ignored) {
                text.append(node.getBody());
                return null;
            }

            @Override public Void visitLink(LinkTree node, Void ignored) {
                if (node.getLabel().isEmpty()) text.append(node.getReference().getSignature());
                else scan(node.getLabel(), ignored);
                return null;
            }

            @Override public Void visitEntity(EntityTree node, Void ignored) {
                String value = docs.getCharacters(node);
                if (value == null) text.append('&').append(node.getName()).append(';');
                else text.append(value);
                return null;
            }
        }.scan(parts, null);
        String summary = text.toString().lines().map(String::trim).filter(line -> !line.isEmpty())
                .findFirst().orElse("");
        return summary.substring(0, summary.offsetByCodePoints(0,
                Math.min(220, summary.codePointCount(0, summary.length()))));
    }

    private static String raw(Tree t) {
        return JavaSource.declaredType(t instanceof ParameterizedTypeTree generic ? generic.getType() : t);
    }

    private static String simple(Tree t) {
        String name = raw(t);
        return name.substring(name.lastIndexOf('.')+1);
    }

    private Decl resolve(Ref ref) {
        String name = raw(ref.type);
        if (types.containsKey(name)) return types.get(name);
        String scope = ref.owner.name;
        while (!scope.isEmpty()) {
            Decl found = types.get(scope + "." + name);
            if (found != null) return found;
            int dot = scope.lastIndexOf('.');
            scope = dot < 0 ? "" : scope.substring(0,dot);
        }
        boolean external = name.startsWith("java.") || name.startsWith("javax.") || name.startsWith("jakarta.");
        Decl wildcard = null;
        for (ImportTree imp : ref.owner.path.getCompilationUnit().getImports()) {
            if (imp.isStatic()) continue;
            String imported = imp.getQualifiedIdentifier().toString();
            if (imported.endsWith("." + name)) {
                if (types.containsKey(imported)) return types.get(imported);
                external |= imported.matches("(java[x]?|jakarta|org\\.springframework)\\..*");
            }
            if (imported.endsWith(".*")) {
                Decl found = types.get(imported.substring(0,imported.length()-1)+name);
                if (found != null) { if (wildcard != null) return null; wildcard=found; }
            }
        }
        if (wildcard != null) return wildcard;
        String last = simple(ref.type);
        if (!external && !last.equals("Object") && last.length() > 1 && Character.isUpperCase(last.codePointAt(0)))
            missing.add(last);
        return null;
    }

    private String kind(Ref ref) {
        if (ref.type instanceof ArrayTypeTree array) return simple(array.getType()).equals("MultipartFile") ? "file" : "json_entity";
        String name = simple(ref.type);
        if (NUMBERS.contains(name) || STRINGS.contains(name) || name.equals("boolean") || name.equals("Boolean")) return "simple";
        if (name.equals("HttpServletRequest") || name.equals("ServletRequest")) return "request";
        if (name.equals("HttpServletResponse") || name.equals("ServletResponse")) return "response";
        if (name.equals("File") || name.equals("MultipartFile")) return "file";
        if (name.equals("Class")) return "class";
        if (LISTS.contains(name) || MAPS.contains(name)) return "json_entity";
        Decl decl=resolve(ref);
        return decl != null && decl.tree.getKind()==Tree.Kind.ENUM ? "enum" : "json_entity";
    }

    private static List<? extends Tree> arguments(Tree type) {
        return type instanceof ParameterizedTypeTree parameterized ? parameterized.getTypeArguments() : List.of();
    }

    private Map<String,Ref> bindings(Ref ref, Decl decl) {
        var result = new HashMap<String,Ref>();
        var args = arguments(ref.type);
        var formal = decl.tree.getTypeParameters();
        for (int i = 0; i < Math.min(formal.size(), args.size()); i++)
            result.put(formal.get(i).getName().toString(), ref.child(args.get(i)));
        return result;
    }

    private static Ref concrete(Ref ref) {
        for (int i = 0; i < 32; i++) {
            if (ref.type instanceof AnnotatedTypeTree annotation) ref = ref.child(annotation.getUnderlyingType());
            else if (ref.type instanceof WildcardTree wildcard && wildcard.getBound() != null) ref = ref.child(wildcard.getBound());
            else if (ref.type instanceof IdentifierTree id && ref.bindings.containsKey(id.getName().toString()))
                ref = ref.bindings.get(id.getName().toString());
            else break;
        }
        return ref;
    }

    private String typeLabel(Ref ref, int depth) {
        if (depth > 32) return "…";
        Tree type = ref.type;
        if (type instanceof AnnotatedTypeTree annotation) return typeLabel(ref.child(annotation.getUnderlyingType()), depth + 1);
        if (type instanceof ArrayTypeTree array) return typeLabel(ref.child(array.getType()), depth + 1) + "[]";
        if (type instanceof WildcardTree wildcard) {
            if (wildcard.getBound() == null) return "?";
            return (type.getKind() == Tree.Kind.EXTENDS_WILDCARD ? "? extends " : "? super ")
                    + typeLabel(ref.child(wildcard.getBound()), depth + 1);
        }
        if (type instanceof IdentifierTree id && ref.bindings.containsKey(id.getName().toString()))
            return typeLabel(ref.bindings.get(id.getName().toString()), depth + 1);
        if (type instanceof ParameterizedTypeTree generic) {
            var args = new StringJoiner(", ", "<", ">");
            for (Tree arg : generic.getTypeArguments()) args.add(typeLabel(ref.child(arg), depth + 1));
            return typeLabel(ref.child(generic.getType()), depth + 1) + args;
        }
        return simple(type);
    }

    private void fields(Ref ref, Decl decl, boolean inherited, Set<String> visited, Map<String,Field> result) {
        if (visited.size() >= 32 || !visited.add(decl.name)) return;
        Map<String,Ref> vars = bindings(ref, decl);
        for (Tree member : decl.tree.getMembers()) {
            if (!(member instanceof VariableTree field) || field.getModifiers().getFlags().contains(Modifier.STATIC)) continue;
            result.putIfAbsent(field.getName().toString(), new Field(field, decl, new Ref(field.getType(), decl, vars)));
        }
        if (inherited && decl.tree.getExtendsClause() != null) {
            Ref parent = new Ref(decl.tree.getExtendsClause(), decl, vars);
            Decl base = resolve(parent);
            if (base != null) fields(parent, base, true, visited, result);
        }
    }

    private final Map<String,Map<String,String>> recordDocs = new HashMap<>();

    private String comment(Field field) {
        DocCommentTree doc = docs.getDocCommentTree(new TreePath(field.owner.path, field.tree));
        if (doc != null) return display(doc.getFullBody());
        if (field.owner.tree.getKind() != Tree.Kind.RECORD) return "";
        return recordDocs.computeIfAbsent(field.owner.name, ignored -> paramDocs(docs.getDocCommentTree(field.owner.path)))
                .getOrDefault(field.tree.getName().toString(), "");
    }

    private JsonObject schema(Ref ref, String path, Decl owner, String comment) {
        var node = new JsonObject();
        node.addProperty("type", typeLabel(ref, 0));
        node.addProperty("owner", owner.tree.getSimpleName().toString());
        node.addProperty("comment", comment);
        node.addProperty("container", "value");
        node.add("fields", new JsonArray());
        fieldSchema.add(path, node);
        return node;
    }

    private static String childPath(String path, String name) {
        return path == null ? null : path + "/" + name;
    }

    // A deeply nested first property must not consume the entire example of its later siblings.
    private int reserveSiblings(int siblings) {
        int reserved = Math.min(siblings, Math.max(0, budget - 1));
        budget -= reserved;
        return reserved;
    }

    private JsonElement collectionValue(Ref ref, Mode mode, int depth, Set<String> active, String path, Decl owner, JsonObject meta) {
        Tree type = ref.type;
        boolean minimal = mode == Mode.SIMPLE;
        var args = arguments(type);
        if (!MAPS.contains(simple(type))) {
            if (meta != null) meta.addProperty("container", "array");
            var arr = new JsonArray();
            Tree element = type instanceof ArrayTypeTree a ? a.getType() : args.isEmpty() ? null : args.get(0);
            if (!minimal && element != null) arr.add(value(ref.child(element), mode, depth + 1, active, childPath(path, "*"), owner, ""));
            return arr;
        }
        if (meta != null) meta.addProperty("container", "map");
        var obj = new JsonObject();
        if (!minimal && args.size() == 2) {
            JsonElement key = value(ref.child(args.get(0)), mode, depth+1, active, null, owner, "");
            JsonElement val = value(ref.child(args.get(1)), mode, depth+1, active, childPath(path, "*"), owner, "");
            if (!key.isJsonNull()) obj.add(key.isJsonPrimitive() ? key.getAsString() : key.toString(), val);
        }
        return obj;
    }

    private static boolean isContainer(Ref ref) {
        return ref.type instanceof ArrayTypeTree || LISTS.contains(simple(ref.type)) || MAPS.contains(simple(ref.type));
    }

    private Ref inheritedCollection(Ref ref, Decl decl, Set<String> visited) {
        if (visited.size() >= 32 || !visited.add(decl.name)) return null;
        var parents = new ArrayList<Tree>(decl.tree.getImplementsClause());
        if (decl.tree.getExtendsClause() != null) parents.add(decl.tree.getExtendsClause());
        Map<String,Ref> vars = bindings(ref, decl);
        for (Tree parent : parents) {
            Ref base = new Ref(parent, decl, vars);
            if (isContainer(base)) return base;
            Decl declaration = resolve(base);
            if (declaration != null) {
                Ref collection = inheritedCollection(base, declaration, visited);
                if (collection != null) return collection;
            }
        }
        return null;
    }

    private JsonElement value(Ref declared, Mode mode, int depth, Set<String> active, String path, Decl owner, String comment) {
        JsonObject meta = mode == Mode.ALL && path != null ? schema(declared, path, owner, comment) : null;
        if (budget <= 0 || depth >= 8) return JsonNull.INSTANCE;
        budget--;
        Ref ref = concrete(declared);
        Tree type = ref.type;
        String name = simple(type);
        boolean minimal = mode == Mode.SIMPLE;
        if (isContainer(ref)) return collectionValue(ref, mode, depth, active, path, owner, meta);
        if (NUMBERS.contains(name)) return minimal ? JsonNull.INSTANCE : new JsonPrimitive(0);
        if (STRINGS.contains(name)) {
            if (minimal) return JsonNull.INSTANCE;
            String sample = switch (name) {
                case "Date", "LocalDateTime" -> now.format(TIMESTAMP);
                case "LocalDate" -> now.toLocalDate().toString();
                default -> "";
            };
            return new JsonPrimitive(sample);
        }
        if (name.equals("boolean") || name.equals("Boolean")) return minimal ? JsonNull.INSTANCE : new JsonPrimitive(false);
        if (Set.of("File","Class","MultipartFile","HttpServletRequest","HttpServletResponse","ServletRequest","ServletResponse").contains(name))
            return JsonNull.INSTANCE;
        Decl decl = resolve(ref);
        if (decl == null) return new JsonObject();
        Ref collection = inheritedCollection(ref, decl, new HashSet<>());
        if (collection != null) return collectionValue(collection, mode, depth, active, path, owner, meta);
        if (decl.tree.getKind() == Tree.Kind.INTERFACE) return new JsonObject();
        if (decl.tree.getKind() == Tree.Kind.ENUM) {
            var constants = new JsonArray();
            var summaries = new JsonObject();
            for (Tree member : decl.tree.getMembers()) {
                if (!(member instanceof VariableTree field) || !(field.getInitializer() instanceof NewClassTree)) continue;
                String constant = field.getName().toString();
                constants.add(constant);
                if (meta != null) {
                    DocCommentTree doc = docs.getDocCommentTree(new TreePath(decl.path, field));
                    if (doc != null) summaries.addProperty(constant, display(doc.getFullBody()));
                }
            }
            if (meta != null) {
                meta.add("enumValues", constants);
                if (!summaries.isEmpty()) meta.add("enumComments", summaries);
            }
            return minimal || constants.size() == 0 ? JsonNull.INSTANCE : constants.get(0);
        }
        if (meta != null) meta.addProperty("container", "object");
        var result = new JsonObject();
        String instance = decl.name + ":" + typeLabel(ref, 0);
        if (minimal) return result;
        if (meta != null) {
            String known = objectSchemas.putIfAbsent(instance, path);
            if (known != null && budget == 0) {
                meta.addProperty("refPath", known);
                meta.add("fields", fieldSchema.getAsJsonObject(known).get("fields"));
                return result;
            }
        }
        if (!active.add(instance)) {
            String ancestor = activePaths.get(instance);
            if (meta != null && ancestor != null) {
                meta.addProperty("refPath", ancestor);
                meta.add("fields", fieldSchema.getAsJsonObject(ancestor).get("fields"));
            }
            return result;
        }
        if (meta != null) activePaths.put(instance, path);
        var children = new LinkedHashMap<String,Field>();
        fields(ref, decl, mode == Mode.ALL, new HashSet<>(), children);
        int remaining = children.size();
        for (var entry : children.entrySet()) {
            if (budget <= 0 && meta == null) break;
            String fieldName = entry.getKey(), fieldPath = childPath(path, fieldName);
            Field field = entry.getValue();
            String summary = meta == null ? "" : comment(field);
            if (meta != null) {
                meta.getAsJsonArray("fields").add(fieldName);
                if (!summary.isBlank()) comments.addProperty(fieldPath, summary);
            }
            if (budget <= 0) {
                // Completion needs every directly declared field, even when examples stop expanding.
                schema(field.type, fieldPath, field.owner, summary);
                continue;
            }
            int reserved = reserveSiblings(--remaining);
            result.add(fieldName, value(field.type, mode, depth+1, active, fieldPath, field.owner, summary));
            budget += reserved;
        }
        active.remove(instance);
        if (meta != null) activePaths.remove(instance);
        return result;
    }
}
