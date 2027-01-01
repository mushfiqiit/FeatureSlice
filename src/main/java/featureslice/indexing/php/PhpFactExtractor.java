package featureslice.indexing.php;

import com.fasterxml.jackson.databind.JsonNode;
import featureslice.indexing.RepositoryLayout;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Extracts declarations, references, calls, instantiations, inheritance edges and includes from
 * one file's PHP-Parser syntax tree.
 *
 * <p>Names are qualified with PHP's rules: the current namespace, {@code use} imports, and the
 * global fallback for unqualified function and constant names (recorded as an ordered candidate
 * list). Cross-file resolution happens afterwards in {@link PhpReferenceResolver}.
 *
 * <p>Receiver classes of member accesses are inferred only from sound local evidence: {@code $this}
 * (the enclosing class), and variables whose every assignment in the function is {@code new C} or
 * whose declared parameter or catch type is a single class {@code C} and which are never reassigned.
 */
public final class PhpFactExtractor {
    private static final int PUBLIC = 1, PROTECTED = 2, PRIVATE = 4, STATIC = 8, ABSTRACT = 16, FINAL = 32,
            READONLY = 64;
    private static final Set<String> SPECIAL_CONSTANTS = Set.of("true", "false", "null");
    private static final int RECEIVER_TEXT_LIMIT = 80;
    private static final int EXPRESSION_TEXT_LIMIT = 300;

    private final RepositoryLayout layout;
    private final Set<String> repositoryFiles;

    /**
     * @param layout          target conventions (file categories, include path helpers)
     * @param repositoryFiles every repository-relative file path, for resolving include targets
     */
    public PhpFactExtractor(RepositoryLayout layout, Set<String> repositoryFiles) {
        this.layout = layout;
        this.repositoryFiles = Set.copyOf(repositoryFiles);
    }

    public FileFacts extract(FileAst file) {
        return new Walker(file).run();
    }

    /** Per-file traversal state. */
    private final class Walker {
        private final FileAst file;
        private final byte[] src;
        private final int[] lineStarts;
        private final FileFacts facts;

        private String namespace = "";
        private final Map<String, String> useClass = new HashMap<>();
        private final Map<String, String> useFunction = new HashMap<>();
        private final Map<String, String> useConst = new HashMap<>();

        private PhpDeclaration classContext;
        private PhpDeclaration enclosing;
        /** Variable name → inferred class name, for the current function scope. */
        private Map<String, String> varTypes = Map.of();
        private int conditionalDepth;
        private int functionDepth;

        Walker(FileAst file) {
            this.file = file;
            this.src = file.content();
            this.lineStarts = lineStarts(src);
            this.facts = new FileFacts(file.path(), sha256(src), lineStarts.length, src.length,
                    layout.category(file.path()), file.errors().size());
        }

        FileFacts run() {
            statements(file.ast());
            return facts;
        }

        // ---------------------------------------------------------------- traversal

        private void statements(JsonNode list) {
            if (list == null || !list.isArray()) {
                return;
            }
            for (JsonNode n : list) {
                node(n);
            }
        }

        /** Generic dispatch: handles the node kinds that carry facts and recurses into everything else. */
        private void node(JsonNode n) {
            if (n == null || n.isNull()) {
                return;
            }
            if (n.isArray()) {
                statements(n);
                return;
            }
            if (!n.isObject()) {
                return;
            }
            String t = type(n);
            if (t == null) {
                children(n);
                return;
            }
            switch (t) {
                case "Stmt_Namespace" -> namespaceStmt(n);
                case "Stmt_Use" -> useStmt(n.path("uses"), n.path("type").asInt(), "");
                case "Stmt_GroupUse" -> useStmt(n.path("uses"), n.path("type").asInt(), name(n.path("prefix")) + "\\");
                case "Stmt_Class", "Stmt_Interface", "Stmt_Trait", "Stmt_Enum" -> classLike(n, null);
                case "Stmt_Function" -> function(n);
                case "Stmt_ClassMethod" -> method(n);
                case "Stmt_Property" -> property(n);
                case "Stmt_ClassConst" -> classConst(n);
                case "Stmt_EnumCase" -> enumCase(n);
                case "Stmt_Const" -> globalConst(n);
                case "Stmt_TraitUse" -> traitUse(n);
                case "Stmt_If", "Stmt_Else", "Stmt_ElseIf", "Stmt_Switch", "Stmt_Case", "Stmt_TryCatch",
                     "Stmt_While", "Stmt_Do", "Stmt_For", "Stmt_Foreach" -> {
                    conditionalDepth++;
                    children(n);
                    conditionalDepth--;
                }
                case "Stmt_Catch" -> {
                    for (JsonNode ty : n.path("types")) {
                        classRef(ty);
                    }
                    conditionalDepth++;
                    statements(n.path("stmts"));
                    conditionalDepth--;
                }
                case "Expr_Closure" -> closure(n);
                case "Expr_ArrowFunction" -> {
                    params(n.path("params"), false);
                    typeHint(n.path("returnType"));
                    node(n.path("expr"));
                }
                case "Expr_FuncCall" -> funcCall(n);
                case "Expr_MethodCall", "Expr_NullsafeMethodCall" -> methodCall(n, t.equals("Expr_NullsafeMethodCall"));
                case "Expr_StaticCall" -> staticCall(n);
                case "Expr_New" -> newExpr(n);
                case "Expr_PropertyFetch", "Expr_NullsafePropertyFetch" -> propertyFetch(n);
                case "Expr_StaticPropertyFetch" -> staticPropertyFetch(n);
                case "Expr_ClassConstFetch" -> classConstFetch(n);
                case "Expr_ConstFetch" -> constFetch(n);
                case "Expr_Instanceof" -> {
                    node(n.path("expr"));
                    JsonNode c = n.path("class");
                    if (isName(c)) {
                        classRef(c);
                    } else {
                        node(c);
                    }
                }
                case "Expr_Include" -> include(n);
                default -> children(n);
            }
        }

        private void children(JsonNode n) {
            var it = n.fields();
            while (it.hasNext()) {
                var e = it.next();
                if (!e.getKey().equals("attributes") && !e.getKey().equals("nodeType")) {
                    node(e.getValue());
                }
            }
        }

        // ---------------------------------------------------------------- namespaces and imports

        private void namespaceStmt(JsonNode n) {
            String saved = namespace;
            var savedClass = new HashMap<>(useClass);
            var savedFn = new HashMap<>(useFunction);
            var savedConst = new HashMap<>(useConst);
            namespace = n.path("name").isNull() ? "" : name(n.path("name"));
            useClass.clear();
            useFunction.clear();
            useConst.clear();
            // PHP-Parser nests the statements that follow an unbraced `namespace X;` inside the
            // namespace node too, so the namespace and its imports end with this node either way.
            statements(n.path("stmts"));
            namespace = saved;
            restore(useClass, savedClass);
            restore(useFunction, savedFn);
            restore(useConst, savedConst);
        }

        private static void restore(Map<String, String> m, Map<String, String> saved) {
            m.clear();
            m.putAll(saved);
        }

        /** type: 1 normal (class), 2 function, 3 constant; 0 inside group uses means "per item". */
        private void useStmt(JsonNode uses, int groupType, String prefix) {
            for (JsonNode u : uses) {
                int ty = groupType != 0 ? groupType : u.path("type").asInt(1);
                String full = prefix + name(u.path("name"));
                String alias = u.path("alias").isNull() || u.path("alias").isMissingNode()
                        ? full.substring(full.lastIndexOf('\\') + 1) : u.path("alias").path("name").asText();
                switch (ty) {
                    case 2 -> useFunction.put(alias.toLowerCase(Locale.ROOT), full);
                    case 3 -> useConst.put(alias, full);
                    default -> useClass.put(alias.toLowerCase(Locale.ROOT), full);
                }
            }
        }

        private String qualify(String shortName) {
            return namespace.isEmpty() ? shortName : namespace + "\\" + shortName;
        }

        /** Fully qualified class name for a Name node (not for self/static/parent). */
        private String className(JsonNode nameNode) {
            String t = type(nameNode);
            String nm = name(nameNode);
            if ("Name_FullyQualified".equals(t)) {
                return nm;
            }
            if ("Name_Relative".equals(t)) {
                return qualify(nm);
            }
            int bs = nm.indexOf('\\');
            String first = bs < 0 ? nm : nm.substring(0, bs);
            String imported = useClass.get(first.toLowerCase(Locale.ROOT));
            if (imported != null) {
                return bs < 0 ? imported : imported + nm.substring(bs);
            }
            return qualify(nm);
        }

        /** Candidate fully qualified names for a function or constant Name node, in PHP lookup order. */
        private List<String> functionOrConstCandidates(JsonNode nameNode, boolean constant) {
            String t = type(nameNode);
            String nm = name(nameNode);
            if ("Name_FullyQualified".equals(t)) {
                return List.of(nm);
            }
            if ("Name_Relative".equals(t)) {
                return List.of(qualify(nm));
            }
            if (nm.indexOf('\\') >= 0) {
                return List.of(className(nameNode)); // qualified names use class imports for the first segment
            }
            String imported = constant ? useConst.get(nm) : useFunction.get(nm.toLowerCase(Locale.ROOT));
            if (imported != null) {
                return List.of(imported);
            }
            return namespace.isEmpty() ? List.of(nm) : List.of(qualify(nm), nm);
        }

        // ---------------------------------------------------------------- declarations

        private void classLike(JsonNode n, String anonymousName) {
            String t = type(n);
            DeclarationKind kind = switch (t) {
                case "Stmt_Interface" -> DeclarationKind.INTERFACE;
                case "Stmt_Trait" -> DeclarationKind.TRAIT;
                case "Stmt_Enum" -> DeclarationKind.ENUM;
                default -> DeclarationKind.CLASS;
            };
            List<String> mods = new ArrayList<>(flagModifiers(n.path("flags").asInt(0), false));
            String shortName;
            String qname;
            if (anonymousName != null) {
                shortName = anonymousName;
                qname = anonymousName;
                mods.add("anonymous");
            } else {
                shortName = n.path("name").path("name").asText();
                qname = qualify(shortName);
            }
            if (conditionalDepth > 0) {
                mods.add("conditional");
            }
            if (functionDepth > 0) {
                mods.add("nested");
            }
            PhpDeclaration decl = declare(qname, shortName, kind, n, null, mods);

            PhpDeclaration savedClass = classContext;
            PhpDeclaration savedEnclosing = enclosing;
            Map<String, String> savedVars = varTypes;
            int savedCond = conditionalDepth;
            classContext = decl;
            enclosing = decl;
            varTypes = Map.of();
            conditionalDepth = 0;

            JsonNode ext = n.path("extends");
            InheritanceKind extKind = InheritanceKind.EXTENDS;
            if (ext.isArray()) { // interface extends A, B
                for (JsonNode e : ext) {
                    inherit(decl, extKind, e);
                }
            } else if (isName(ext)) {
                inherit(decl, extKind, ext);
            }
            for (JsonNode i : n.path("implements")) {
                inherit(decl, InheritanceKind.IMPLEMENTS, i);
            }
            attrGroups(n.path("attrGroups"));
            statements(n.path("stmts"));

            classContext = savedClass;
            enclosing = savedEnclosing;
            varTypes = savedVars;
            conditionalDepth = savedCond;
        }

        private void inherit(PhpDeclaration child, InheritanceKind kind, JsonNode nameNode) {
            String parent = className(nameNode);
            facts.inheritances.add(new PhpInheritance(child, kind, parent, location(nameNode)));
            addClassReference(parent, nameNode);
        }

        private void traitUse(JsonNode n) {
            for (JsonNode tr : n.path("traits")) {
                if (classContext != null) {
                    inherit(classContext, InheritanceKind.USES_TRAIT, tr);
                }
            }
            for (JsonNode a : n.path("adaptations")) {
                JsonNode tr = a.path("trait");
                if (isName(tr)) {
                    classRef(tr);
                }
                for (JsonNode ins : a.path("insteadof")) {
                    classRef(ins);
                }
            }
        }

        private void function(JsonNode n) {
            String shortName = n.path("name").path("name").asText();
            List<String> mods = new ArrayList<>();
            if (conditionalDepth > 0) {
                mods.add("conditional");
            }
            if (functionDepth > 0 || classContext != null) {
                mods.add("nested");
            }
            PhpDeclaration decl = declare(qualify(shortName), shortName, DeclarationKind.FUNCTION, n, null, mods);
            functionBody(n, decl, false);
        }

        private void method(JsonNode n) {
            String shortName = n.path("name").path("name").asText();
            List<String> mods = new ArrayList<>(flagModifiers(n.path("flags").asInt(0), true));
            if (n.path("stmts").isNull()) {
                mods.add("bodyless");
            }
            String owner = classContext == null ? "?" : classContext.qname();
            PhpDeclaration decl = declare(owner + "::" + shortName, shortName, DeclarationKind.METHOD, n,
                    classContext, mods);
            functionBody(n, decl, shortName.equalsIgnoreCase("__construct"));
        }

        /** Shared handling of function and method bodies: parameters, local type inference, statements. */
        private void functionBody(JsonNode n, PhpDeclaration decl, boolean constructor) {
            PhpDeclaration savedEnclosing = enclosing;
            Map<String, String> savedVars = varTypes;
            int savedCond = conditionalDepth;
            enclosing = decl;
            conditionalDepth = 0;
            functionDepth++;
            attrGroups(n.path("attrGroups"));
            Map<String, String> paramTypes = params(n.path("params"), constructor);
            typeHint(n.path("returnType"));
            varTypes = inferLocalTypes(n.path("stmts"), paramTypes);
            statements(n.path("stmts"));
            functionDepth--;
            enclosing = savedEnclosing;
            varTypes = savedVars;
            conditionalDepth = savedCond;
        }

        private void closure(JsonNode n) {
            Map<String, String> savedVars = varTypes;
            functionDepth++;
            attrGroups(n.path("attrGroups"));
            Map<String, String> paramTypes = params(n.path("params"), false);
            typeHint(n.path("returnType"));
            varTypes = inferLocalTypes(n.path("stmts"), paramTypes);
            statements(n.path("stmts"));
            functionDepth--;
            varTypes = savedVars;
        }

        /** Records parameter type references and promoted properties; returns single-class parameter types. */
        private Map<String, String> params(JsonNode params, boolean constructor) {
            Map<String, String> types = new HashMap<>();
            for (JsonNode p : params) {
                attrGroups(p.path("attrGroups"));
                typeHint(p.path("type"));
                node(p.path("default"));
                String var = p.path("var").path("name").isTextual() ? p.path("var").path("name").asText() : null;
                String single = singleClassType(p.path("type"));
                if (var != null && single != null && !p.path("variadic").asBoolean(false)) {
                    types.put(var, single);
                }
                int flags = p.path("flags").asInt(0);
                if (constructor && flags != 0 && var != null && classContext != null) {
                    List<String> mods = new ArrayList<>(flagModifiers(flags, true));
                    mods.add("promoted");
                    declare(classContext.qname() + "::$" + var, var, DeclarationKind.PROPERTY, p, classContext, mods);
                }
            }
            return types;
        }

        private void property(JsonNode n) {
            List<String> mods = flagModifiers(n.path("flags").asInt(0), true);
            typeHint(n.path("type"));
            attrGroups(n.path("attrGroups"));
            for (JsonNode item : n.path("props")) {
                String nm = item.path("name").path("name").asText();
                String owner = classContext == null ? "?" : classContext.qname();
                declare(owner + "::$" + nm, nm, DeclarationKind.PROPERTY, item, classContext, mods);
                node(item.path("default"));
            }
            node(n.path("hooks"));
        }

        private void classConst(JsonNode n) {
            List<String> mods = flagModifiers(n.path("flags").asInt(0), true);
            typeHint(n.path("type"));
            attrGroups(n.path("attrGroups"));
            for (JsonNode c : n.path("consts")) {
                String nm = c.path("name").path("name").asText();
                String owner = classContext == null ? "?" : classContext.qname();
                declare(owner + "::" + nm, nm, DeclarationKind.CLASS_CONSTANT, c, classContext, mods);
                node(c.path("value"));
            }
        }

        private void enumCase(JsonNode n) {
            String nm = n.path("name").path("name").asText();
            String owner = classContext == null ? "?" : classContext.qname();
            declare(owner + "::" + nm, nm, DeclarationKind.ENUM_CASE, n, classContext, List.of());
            node(n.path("expr"));
        }

        private void globalConst(JsonNode n) {
            List<String> mods = conditionalDepth > 0 ? List.of("conditional") : List.of();
            for (JsonNode c : n.path("consts")) {
                String nm = c.path("name").path("name").asText();
                declare(qualify(nm), nm, DeclarationKind.CONSTANT, c, null, mods);
                node(c.path("value"));
            }
        }

        private PhpDeclaration declare(String qname, String shortName, DeclarationKind kind, JsonNode n,
                                       PhpDeclaration container, List<String> mods) {
            PhpDeclaration d = new PhpDeclaration(qname, shortName, kind, location(n), container, mods);
            facts.declarations.add(d);
            return d;
        }

        private List<String> flagModifiers(int flags, boolean member) {
            List<String> m = new ArrayList<>();
            if ((flags & PUBLIC) != 0) m.add("public");
            if ((flags & PROTECTED) != 0) m.add("protected");
            if ((flags & PRIVATE) != 0) m.add("private");
            if (member && (flags & (PUBLIC | PROTECTED | PRIVATE)) == 0) m.add("public");
            if ((flags & STATIC) != 0) m.add("static");
            if ((flags & ABSTRACT) != 0) m.add("abstract");
            if ((flags & FINAL) != 0) m.add("final");
            if ((flags & READONLY) != 0) m.add("readonly");
            return m;
        }

        private void attrGroups(JsonNode groups) {
            for (JsonNode g : groups) {
                for (JsonNode a : g.path("attrs")) {
                    if (isName(a.path("name"))) {
                        classRef(a.path("name"));
                    }
                    node(a.path("args"));
                }
            }
        }

        // ---------------------------------------------------------------- type hints and class references

        private void typeHint(JsonNode t) {
            if (t == null || t.isNull() || t.isMissingNode()) {
                return;
            }
            switch (String.valueOf(type(t))) {
                case "NullableType" -> typeHint(t.path("type"));
                case "UnionType", "IntersectionType" -> {
                    for (JsonNode x : t.path("types")) {
                        typeHint(x);
                    }
                }
                case "Name", "Name_FullyQualified", "Name_Relative" -> classRef(t);
                default -> { } // Identifier: scalar/builtin type keyword
            }
        }

        /** Single class named by a type (C or ?C), else null. */
        private String singleClassType(JsonNode t) {
            if (t == null || t.isNull() || t.isMissingNode()) {
                return null;
            }
            if ("NullableType".equals(type(t))) {
                return singleClassType(t.path("type"));
            }
            if (isName(t)) {
                String lower = name(t).toLowerCase(Locale.ROOT);
                if (lower.equals("self") || lower.equals("static")) {
                    return classContext == null ? null : classContext.qname();
                }
                if (lower.equals("parent")) {
                    return null;
                }
                return className(t);
            }
            return null;
        }

        /** CLASS_REFERENCE for a Name node, handling self/static/parent. */
        private void classRef(JsonNode nameNode) {
            String lower = name(nameNode).toLowerCase(Locale.ROOT);
            switch (lower) {
                case "self", "static", "parent" -> facts.references.add(new PhpReference(
                        ReferenceKind.CLASS_REFERENCE, List.of(), name(nameNode), "", location(nameNode), enclosing,
                        classContext, scopeOf(lower), null, false));
                default -> addClassReference(className(nameNode), nameNode);
            }
        }

        private void addClassReference(String fqn, JsonNode at) {
            facts.references.add(new PhpReference(ReferenceKind.CLASS_REFERENCE, List.of(fqn), fqn, "",
                    location(at), enclosing, classContext, PhpReference.ScopeKind.NAMED_CLASS, fqn, false));
        }

        private PhpReference.ScopeKind scopeOf(String lowerSpecial) {
            return switch (lowerSpecial) {
                case "self" -> PhpReference.ScopeKind.SELF;
                case "static" -> PhpReference.ScopeKind.STATIC;
                default -> PhpReference.ScopeKind.PARENT;
            };
        }

        // ---------------------------------------------------------------- expressions

        private void funcCall(JsonNode n) {
            JsonNode nm = n.path("name");
            PhpReference r;
            if (isName(nm)) {
                List<String> cands = functionOrConstCandidates(nm, false);
                r = new PhpReference(ReferenceKind.FUNCTION_CALL, cands, cands.get(0), "", location(n), enclosing,
                        classContext, PhpReference.ScopeKind.NONE, null, false);
                if (name(nm).equalsIgnoreCase("define")) {
                    defineConstant(n);
                }
            } else {
                node(nm);
                r = new PhpReference(ReferenceKind.FUNCTION_CALL, List.of(), "", text(nm, RECEIVER_TEXT_LIMIT),
                        location(n), enclosing, classContext, PhpReference.ScopeKind.NONE, null, true);
            }
            r.argumentCount = argumentCount(n.path("args"));
            facts.references.add(r);
            node(n.path("args"));
        }

        /** {@code define("NAME", value)} with a literal name declares a global constant. */
        private void defineConstant(JsonNode call) {
            JsonNode args = call.path("args");
            if (args.size() >= 1 && "Scalar_String".equals(type(args.get(0).path("value")))) {
                String nm = args.get(0).path("value").path("value").asText();
                List<String> mods = new ArrayList<>(List.of("define"));
                if (conditionalDepth > 0) {
                    mods.add("conditional");
                }
                declare(nm, nm.substring(nm.lastIndexOf('\\') + 1), DeclarationKind.CONSTANT, call, null, mods);
            }
        }

        private void methodCall(JsonNode n, boolean nullsafe) {
            memberAccess(n, ReferenceKind.METHOD_CALL, nullsafe);
        }

        private void propertyFetch(JsonNode n) {
            memberAccess(n, ReferenceKind.PROPERTY_FETCH, type(n).startsWith("Expr_Nullsafe"));
        }

        /** {@code $receiver->name(...)} and {@code $receiver->name}. */
        private void memberAccess(JsonNode n, ReferenceKind kind, boolean nullsafe) {
            JsonNode var = n.path("var");
            JsonNode nm = n.path("name");
            boolean dynamic = !"Identifier".equals(type(nm));
            String member = dynamic ? "" : nm.path("name").asText();
            PhpReference.ScopeKind scope;
            String scopeClass = null;
            String varName = "Expr_Variable".equals(type(var)) && var.path("name").isTextual()
                    ? var.path("name").asText() : null;
            if ("this".equals(varName)) {
                scope = PhpReference.ScopeKind.THIS;
            } else if (varName != null && varTypes.containsKey(varName)) {
                scope = PhpReference.ScopeKind.TYPED_VARIABLE;
                scopeClass = varTypes.get(varName);
            } else {
                scope = PhpReference.ScopeKind.UNKNOWN;
            }
            PhpReference r = new PhpReference(kind, dynamic ? List.of() : List.of(member), member,
                    text(var, RECEIVER_TEXT_LIMIT), location(n), enclosing, classContext, scope, scopeClass, dynamic);
            r.nullsafe = nullsafe;
            if (kind == ReferenceKind.METHOD_CALL) {
                r.argumentCount = argumentCount(n.path("args"));
            }
            facts.references.add(r);
            node(var);
            if (dynamic) {
                node(nm);
            }
            node(n.path("args"));
        }

        private void staticCall(JsonNode n) {
            staticMember(n, ReferenceKind.STATIC_CALL, "Identifier");
            node(n.path("args"));
        }

        private void staticPropertyFetch(JsonNode n) {
            staticMember(n, ReferenceKind.STATIC_PROPERTY_FETCH, "VarLikeIdentifier");
        }

        private void classConstFetch(JsonNode n) {
            JsonNode nm = n.path("name");
            if ("Identifier".equals(type(nm)) && nm.path("name").asText().equalsIgnoreCase("class")) {
                JsonNode c = n.path("class");
                if (isName(c)) {
                    classRef(c); // X::class names the class
                } else {
                    node(c);
                }
                return;
            }
            staticMember(n, ReferenceKind.CLASS_CONSTANT_FETCH, "Identifier");
        }

        /** {@code Class::member}: static calls, static properties, class constants. */
        private PhpReference staticMember(JsonNode n, ReferenceKind kind, String identifierType) {
            JsonNode cls = n.path("class");
            JsonNode nm = n.path("name");
            boolean dynamic = !identifierType.equals(type(nm));
            String member = dynamic ? "" : nm.path("name").asText();
            PhpReference.ScopeKind scope;
            String scopeClass = null;
            String receiver;
            if (isName(cls)) {
                String lower = name(cls).toLowerCase(Locale.ROOT);
                receiver = name(cls);
                switch (lower) {
                    case "self", "static", "parent" -> scope = scopeOf(lower);
                    default -> {
                        scope = PhpReference.ScopeKind.NAMED_CLASS;
                        scopeClass = className(cls);
                        receiver = scopeClass;
                        addClassReference(scopeClass, cls);
                    }
                }
            } else {
                scope = PhpReference.ScopeKind.DYNAMIC_CLASS;
                receiver = text(cls, RECEIVER_TEXT_LIMIT);
                node(cls);
            }
            PhpReference r = new PhpReference(kind, dynamic ? List.of() : List.of(member), member, receiver,
                    location(n), enclosing, classContext, scope, scopeClass, dynamic);
            if (kind == ReferenceKind.STATIC_CALL) {
                r.argumentCount = argumentCount(n.path("args"));
            }
            facts.references.add(r);
            if (dynamic) {
                node(nm);
            }
            return r;
        }

        private void newExpr(JsonNode n) {
            JsonNode cls = n.path("class");
            PhpReference r;
            if ("Stmt_Class".equals(type(cls))) {
                String anon = "class@anonymous@" + file.path() + ":" + line(cls);
                int before = facts.declarations.size();
                node(n.path("args"));
                classLike(cls, anon);
                PhpDeclaration decl = facts.declarations.get(before);
                r = new PhpReference(ReferenceKind.INSTANTIATION, List.of(anon), anon, "", location(n), enclosing,
                        classContext, PhpReference.ScopeKind.NONE, null, false);
                r.anonymousClass = decl;
                r.argumentCount = argumentCount(n.path("args"));
                facts.references.add(r);
                return;
            }
            if (isName(cls)) {
                String lower = name(cls).toLowerCase(Locale.ROOT);
                if (lower.equals("self") || lower.equals("static") || lower.equals("parent")) {
                    r = new PhpReference(ReferenceKind.INSTANTIATION, List.of(), name(cls), "", location(n),
                            enclosing, classContext, scopeOf(lower), null, false);
                } else {
                    String fqn = className(cls);
                    r = new PhpReference(ReferenceKind.INSTANTIATION, List.of(fqn), fqn, "", location(n), enclosing,
                            classContext, PhpReference.ScopeKind.NAMED_CLASS, fqn, false);
                }
            } else {
                node(cls);
                r = new PhpReference(ReferenceKind.INSTANTIATION, List.of(), "", text(cls, RECEIVER_TEXT_LIMIT),
                        location(n), enclosing, classContext, PhpReference.ScopeKind.DYNAMIC_CLASS, null, true);
            }
            r.argumentCount = argumentCount(n.path("args"));
            facts.references.add(r);
            node(n.path("args"));
        }

        private void constFetch(JsonNode n) {
            JsonNode nm = n.path("name");
            if (SPECIAL_CONSTANTS.contains(name(nm).toLowerCase(Locale.ROOT))) {
                return;
            }
            List<String> cands = functionOrConstCandidates(nm, true);
            facts.references.add(new PhpReference(ReferenceKind.CONSTANT_FETCH, cands, cands.get(0), "", location(n),
                    enclosing, classContext, PhpReference.ScopeKind.NONE, null, false));
        }

        private int argumentCount(JsonNode args) {
            int c = 0;
            for (JsonNode a : args) {
                if ("Arg".equals(type(a))) {
                    c++;
                }
            }
            return c;
        }

        // ---------------------------------------------------------------- includes

        private void include(JsonNode n) {
            JsonNode expr = n.path("expr");
            IncludeKind kind = IncludeKind.values()[Math.max(0, Math.min(3, n.path("type").asInt(1) - 1))];
            PathValue evaluated = evaluatePath(expr);
            // An absolute filesystem path lies outside the repository: treated as not evaluable.
            PathValue v = evaluated != null && !evaluated.anchored && evaluated.path.startsWith("/") ? null : evaluated;
            Resolution res;
            String target = null;
            if (v == null) {
                res = Resolution.DYNAMIC;
            } else {
                Optional<String> t = v.anchored ? normalize(v.path)
                        : normalize(parentDir(file.path()) + "/" + v.path).filter(repositoryFiles::contains)
                                .or(() -> normalize(v.path));
                if (t.isPresent() && repositoryFiles.contains(t.get())) {
                    res = Resolution.RESOLVED;
                    target = t.get();
                } else {
                    res = Resolution.UNRESOLVED;
                }
            }
            facts.includes.add(new PhpInclude(file.path(), kind, text(expr, EXPRESSION_TEXT_LIMIT), location(n),
                    enclosing, res, target));
            node(expr);
        }

        /** A statically evaluated path: anchored (relative to the repository root) or a bare relative literal. */
        private record PathValue(String path, boolean anchored) {}

        private PathValue evaluatePath(JsonNode e) {
            String t = String.valueOf(type(e));
            switch (t) {
                case "Scalar_String" -> {
                    return new PathValue(e.path("value").asText(), false);
                }
                case "Scalar_MagicConst_Dir" -> {
                    return new PathValue(parentDir(file.path()), true);
                }
                case "Scalar_MagicConst_File" -> {
                    return new PathValue(file.path(), true);
                }
                case "Expr_BinaryOp_Concat" -> {
                    PathValue l = evaluatePath(e.path("left"));
                    PathValue r = evaluatePath(e.path("right"));
                    if (l == null || r == null || r.anchored) {
                        return null;
                    }
                    return new PathValue(l.path + r.path, l.anchored);
                }
                case "Expr_FuncCall" -> {
                    if (isName(e.path("name")) && name(e.path("name")).equalsIgnoreCase("dirname")) {
                        JsonNode args = e.path("args");
                        PathValue inner = args.size() >= 1 ? evaluatePath(args.get(0).path("value")) : null;
                        int levels = args.size() >= 2 && "Scalar_Int".equals(type(args.get(1).path("value")))
                                ? args.get(1).path("value").path("value").asInt() : 1;
                        if (inner == null || !inner.anchored || args.size() > 2) {
                            return null;
                        }
                        String p = inner.path;
                        for (int i = 0; i < levels; i++) {
                            p = parentDir(p);
                        }
                        return new PathValue(p, true);
                    }
                    return layoutCall(null, e);
                }
                case "Expr_StaticCall" -> {
                    if (isName(e.path("class"))) {
                        return layoutCall(name(e.path("class")).toLowerCase(Locale.ROOT), e);
                    }
                    return null;
                }
                case "Expr_StaticPropertyFetch" -> {
                    if (isName(e.path("class")) && "VarLikeIdentifier".equals(type(e.path("name")))) {
                        return layout.evaluatePathProperty(name(e.path("class")).toLowerCase(Locale.ROOT),
                                e.path("name").path("name").asText()).map(p -> new PathValue(p, true)).orElse(null);
                    }
                    return null;
                }
                default -> {
                    return null;
                }
            }
        }

        private PathValue layoutCall(String lowerClass, JsonNode call) {
            JsonNode nm = call.path("name");
            String method = "Identifier".equals(type(nm)) || isName(nm) ? name(nm).toLowerCase(Locale.ROOT) : null;
            JsonNode args = call.path("args");
            if (method == null || args.size() != 1 || !"Scalar_String".equals(type(args.get(0).path("value")))) {
                return null;
            }
            return layout.evaluatePathCall(lowerClass, method, args.get(0).path("value").path("value").asText())
                    .map(p -> new PathValue(p, true)).orElse(null);
        }

        // ---------------------------------------------------------------- local type inference

        /**
         * Variables with a single statically known class in this function body: the parameter or
         * catch type if never reassigned, or the class of {@code new C} if every assignment is
         * {@code new C}. Nested functions, closures and classes are not searched.
         */
        private Map<String, String> inferLocalTypes(JsonNode stmts, Map<String, String> paramTypes) {
            Map<String, List<String>> assigned = new HashMap<>();
            Set<String> other = new HashSet<>();
            collectAssignments(stmts, assigned, other);
            Map<String, String> types = new HashMap<>();
            for (var e : paramTypes.entrySet()) {
                String v = e.getKey();
                List<String> news = assigned.getOrDefault(v, List.of());
                if (!other.contains(v) && news.stream().allMatch(e.getValue()::equalsIgnoreCase)) {
                    types.put(v, e.getValue());
                }
            }
            for (var e : assigned.entrySet()) {
                String v = e.getKey();
                if (paramTypes.containsKey(v) || other.contains(v) || e.getValue().isEmpty()) {
                    continue;
                }
                String first = e.getValue().get(0);
                if (first != null && e.getValue().stream().allMatch(first::equalsIgnoreCase)) {
                    types.put(v, first);
                }
            }
            types.remove("this");
            return types;
        }

        /** assigned: var → classes of `new C` assignments; other: vars assigned anything else. */
        private void collectAssignments(JsonNode n, Map<String, List<String>> assigned, Set<String> other) {
            if (n == null || n.isNull()) {
                return;
            }
            if (n.isArray()) {
                for (JsonNode x : n) {
                    collectAssignments(x, assigned, other);
                }
                return;
            }
            if (!n.isObject()) {
                return;
            }
            String t = String.valueOf(type(n));
            switch (t) {
                case "Stmt_Function", "Stmt_Class", "Stmt_Interface", "Stmt_Trait", "Stmt_Enum", "Expr_Closure",
                     "Expr_ArrowFunction" -> {
                    return;
                }
                case "Expr_Assign" -> {
                    JsonNode var = n.path("var");
                    JsonNode val = n.path("expr");
                    String vn = simpleVar(var);
                    if (vn != null) {
                        if ("Expr_New".equals(type(val)) && isName(val.path("class"))
                                && !isSpecial(name(val.path("class")))) {
                            assigned.computeIfAbsent(vn, k -> new ArrayList<>()).add(className(val.path("class")));
                        } else {
                            other.add(vn);
                        }
                    } else {
                        markAllVars(var, other);
                    }
                    collectAssignments(val, assigned, other);
                    return;
                }
                case "Expr_AssignRef", "Expr_AssignOp_Coalesce", "Expr_AssignOp_Concat", "Expr_PreInc", "Expr_PreDec",
                     "Expr_PostInc", "Expr_PostDec" -> markAllVars(n.path("var"), other);
                case "Stmt_Foreach" -> {
                    markAllVars(n.path("keyVar"), other);
                    markAllVars(n.path("valueVar"), other);
                }
                case "Stmt_Catch" -> markAllVars(n.path("var"), other);
                case "Stmt_Global", "Stmt_Static", "Stmt_Unset" -> markAllVars(n, other);
                default -> {
                    if (t.startsWith("Expr_AssignOp_")) {
                        markAllVars(n.path("var"), other);
                    }
                }
            }
            var it = n.fields();
            while (it.hasNext()) {
                var e = it.next();
                if (!e.getKey().equals("attributes")) {
                    collectAssignments(e.getValue(), assigned, other);
                }
            }
        }

        private void markAllVars(JsonNode n, Set<String> out) {
            if (n == null || n.isNull()) {
                return;
            }
            if (n.isArray()) {
                for (JsonNode x : n) {
                    markAllVars(x, out);
                }
                return;
            }
            if (!n.isObject()) {
                return;
            }
            String vn = simpleVar(n);
            if (vn != null) {
                out.add(vn);
            }
            var it = n.fields();
            while (it.hasNext()) {
                var e = it.next();
                if (!e.getKey().equals("attributes")) {
                    markAllVars(e.getValue(), out);
                }
            }
        }

        private String simpleVar(JsonNode n) {
            return "Expr_Variable".equals(type(n)) && n.path("name").isTextual() ? n.path("name").asText() : null;
        }

        private boolean isSpecial(String nm) {
            String l = nm.toLowerCase(Locale.ROOT);
            return l.equals("self") || l.equals("static") || l.equals("parent");
        }

        // ---------------------------------------------------------------- positions and text

        private SourceLocation location(JsonNode n) {
            JsonNode a = n.path("attributes");
            int sp = a.path("startFilePos").asInt(-1);
            int ep = a.path("endFilePos").asInt(-1);
            if (sp < 0 || ep < 0) {
                int l = a.path("startLine").asInt(1);
                return new SourceLocation(file.path(), l, 1, a.path("endLine").asInt(l), 1);
            }
            int sl = lineOf(sp);
            int el = lineOf(ep);
            return new SourceLocation(file.path(), sl, sp - lineStarts[sl - 1] + 1, el, ep - lineStarts[el - 1] + 1);
        }

        private int line(JsonNode n) {
            return location(n).startLine();
        }

        private int lineOf(int pos) {
            int i = Arrays.binarySearch(lineStarts, pos);
            return i >= 0 ? i + 1 : -i - 1;
        }

        /** Source text of a node (UTF-8), whitespace-collapsed and truncated. */
        private String text(JsonNode n, int limit) {
            JsonNode a = n.path("attributes");
            int sp = a.path("startFilePos").asInt(-1);
            int ep = a.path("endFilePos").asInt(-1);
            if (sp < 0 || ep < sp || ep >= src.length) {
                return "";
            }
            String s = new String(src, sp, ep - sp + 1, StandardCharsets.UTF_8).replaceAll("\\s+", " ");
            return s.length() <= limit ? s : s.substring(0, limit - 3) + "...";
        }
    }

    // -------------------------------------------------------------------- helpers

    static String type(JsonNode n) {
        JsonNode t = n == null ? null : n.get("nodeType");
        return t == null ? null : t.asText();
    }

    static boolean isName(JsonNode n) {
        String t = type(n);
        return "Name".equals(t) || "Name_FullyQualified".equals(t) || "Name_Relative".equals(t);
    }

    /** Text of a Name or Identifier node. */
    static String name(JsonNode n) {
        JsonNode nm = n.path("name");
        return nm.isTextual() ? nm.asText() : "";
    }

    static String parentDir(String path) {
        int i = path.lastIndexOf('/');
        return i < 0 ? "" : path.substring(0, i);
    }

    /** Normalizes "a/./b/../c" to "a/c"; empty if it escapes the repository root. */
    static Optional<String> normalize(String path) {
        List<String> out = new ArrayList<>();
        for (String seg : path.split("/")) {
            if (seg.isEmpty() || seg.equals(".")) {
                continue;
            }
            if (seg.equals("..")) {
                if (out.isEmpty()) {
                    return Optional.empty();
                }
                out.remove(out.size() - 1);
            } else {
                out.add(seg);
            }
        }
        return Optional.of(String.join("/", out));
    }

    static int[] lineStarts(byte[] src) {
        List<Integer> starts = new ArrayList<>();
        starts.add(0);
        for (int i = 0; i < src.length; i++) {
            if (src[i] == '\n' && i + 1 < src.length) {
                starts.add(i + 1);
            }
        }
        return starts.stream().mapToInt(Integer::intValue).toArray();
    }

    static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
