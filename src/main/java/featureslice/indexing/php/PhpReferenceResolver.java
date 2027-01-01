package featureslice.indexing.php;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Resolves every reference and inheritance edge across all extracted files.
 *
 * <p>Classification (schema {@code fsphp.Resolution}):
 * <ul>
 *   <li><b>resolved</b>: exactly one repository declaration is the target. Late-bound accesses
 *       ({@code $this->m()}, {@code static::m()}, typed variables, {@code new static}) count as
 *       resolved only if no subclass or implementer overrides the member.</li>
 *   <li><b>ambiguous</b>: several candidate declarations (duplicate or conditional definitions,
 *       overrides reachable by late binding, a repository definition that shadows a PHP built-in),
 *       or the receiver's class is unknown. Then every repository member with that name is a
 *       candidate.</li>
 *   <li><b>unresolved</b>: no repository declaration and not a PHP built-in.</li>
 *   <li><b>builtin</b>: a PHP internal symbol of the indexing runtime.</li>
 *   <li><b>dynamic</b>: the name itself is computed at runtime, or the member is reached only through
 *       {@code __call}, {@code __callStatic} or {@code __get}.</li>
 * </ul>
 */
public final class PhpReferenceResolver {
    private final PhpBuiltins builtins;

    private final Map<String, List<PhpDeclaration>> classes = new HashMap<>();
    private final Map<String, List<PhpDeclaration>> functions = new HashMap<>();
    private final Map<String, List<PhpDeclaration>> constants = new HashMap<>();
    /** Members by kind → lower-cased (methods) or exact (others) name → declarations, across all classes. */
    private final Map<DeclarationKind, Map<String, List<PhpDeclaration>>> membersByName = new EnumMap<>(DeclarationKind.class);
    /** Per class: own members keyed by {@link #memberKey}. */
    private final Map<PhpDeclaration, Map<String, List<PhpDeclaration>>> ownMembers = new IdentityHashMap<>();
    /** Per class: resolved inheritance edges. */
    private final Map<PhpDeclaration, List<PhpInheritance>> edges = new IdentityHashMap<>();
    /** Per class: classes that extend or implement it directly. */
    private final Map<PhpDeclaration, List<PhpDeclaration>> children = new IdentityHashMap<>();

    public PhpReferenceResolver(PhpBuiltins builtins) {
        this.builtins = builtins;
    }

    /** Resolves all inheritance edges and references in place. */
    public void resolve(List<FileFacts> files) {
        for (FileFacts f : files) {
            for (PhpDeclaration d : f.declarations) {
                index(d);
            }
        }
        for (FileFacts f : files) {
            for (PhpInheritance h : f.inheritances) {
                Lookup l = lookupClass(h.parentName);
                h.resolution = l.resolution;
                h.parents.addAll(l.targets);
                edges.computeIfAbsent(h.child, k -> new ArrayList<>()).add(h);
                for (PhpDeclaration p : l.targets) {
                    if (h.kind != InheritanceKind.USES_TRAIT) {
                        children.computeIfAbsent(p, k -> new ArrayList<>()).add(h.child);
                    }
                }
            }
        }
        for (FileFacts f : files) {
            for (PhpReference r : f.references) {
                Lookup l = resolveReference(r);
                r.resolution = l.resolution;
                r.targets.addAll(l.targets);
            }
        }
    }

    private void index(PhpDeclaration d) {
        switch (d.kind()) {
            case CLASS, INTERFACE, TRAIT, ENUM -> classes.computeIfAbsent(lower(d.qname()), k -> new ArrayList<>()).add(d);
            case FUNCTION -> functions.computeIfAbsent(lower(d.qname()), k -> new ArrayList<>()).add(d);
            case CONSTANT -> constants.computeIfAbsent(d.qname(), k -> new ArrayList<>()).add(d);
            default -> {
                if (d.container() != null) {
                    String key = memberKey(d.kind(), d.name());
                    ownMembers.computeIfAbsent(d.container(), k -> new HashMap<>())
                            .computeIfAbsent(key, k -> new ArrayList<>()).add(d);
                    membersByName.computeIfAbsent(normalKind(d.kind()), k -> new HashMap<>())
                            .computeIfAbsent(key, k -> new ArrayList<>()).add(d);
                }
            }
        }
    }

    /** Enum cases are looked up like class constants. */
    private static DeclarationKind normalKind(DeclarationKind k) {
        return k == DeclarationKind.ENUM_CASE ? DeclarationKind.CLASS_CONSTANT : k;
    }

    private static String memberKey(DeclarationKind kind, String name) {
        return switch (normalKind(kind)) {
            case METHOD -> "m:" + lower(name);
            case PROPERTY -> "p:" + name;
            default -> "c:" + name;
        };
    }

    private static DeclarationKind memberKindOf(ReferenceKind k) {
        return switch (k) {
            case METHOD_CALL, STATIC_CALL -> DeclarationKind.METHOD;
            case PROPERTY_FETCH, STATIC_PROPERTY_FETCH -> DeclarationKind.PROPERTY;
            default -> DeclarationKind.CLASS_CONSTANT;
        };
    }

    /** Result of a lookup. */
    record Lookup(Resolution resolution, List<PhpDeclaration> targets) {
        static Lookup of(Resolution r) {
            return new Lookup(r, List.of());
        }

        static Lookup fromCandidates(List<PhpDeclaration> c) {
            return new Lookup(c.size() == 1 ? Resolution.RESOLVED : Resolution.AMBIGUOUS, List.copyOf(c));
        }
    }

    // -------------------------------------------------------------------- references

    private Lookup resolveReference(PhpReference r) {
        if (r.dynamicName) {
            return Lookup.of(Resolution.DYNAMIC);
        }
        return switch (r.kind) {
            case FUNCTION_CALL -> lookupGlobal(r.candidates, functions, true);
            case CONSTANT_FETCH -> lookupGlobal(r.candidates, constants, false);
            case CLASS_REFERENCE, INSTANTIATION -> {
                if (r.anonymousClass != null) {
                    yield new Lookup(Resolution.RESOLVED, List.of(r.anonymousClass));
                }
                yield switch (r.scope) {
                    case SELF -> r.classContext == null ? Lookup.of(Resolution.UNRESOLVED)
                            : new Lookup(Resolution.RESOLVED, List.of(r.classContext));
                    case STATIC -> {
                        if (r.classContext == null) {
                            yield Lookup.of(Resolution.UNRESOLVED);
                        }
                        List<PhpDeclaration> all = new ArrayList<>();
                        all.add(r.classContext);
                        all.addAll(descendants(r.classContext));
                        yield Lookup.fromCandidates(all);
                    }
                    case PARENT -> parentsOf(r.classContext);
                    default -> lookupClass(r.candidates.get(0));
                };
            }
            default -> resolveMember(r);
        };
    }

    /** Functions and constants: PHP tries the namespaced name, then the global name. */
    private Lookup lookupGlobal(List<String> candidates, Map<String, List<PhpDeclaration>> table, boolean function) {
        for (String c : candidates) {
            List<PhpDeclaration> decls = table.getOrDefault(function ? lower(c) : c, List.of());
            boolean builtin = function ? builtins.isFunction(c) : builtins.isConstant(c);
            if (!decls.isEmpty()) {
                // A repository definition of a built-in name (e.g. a polyfill) is runtime-dependent.
                return builtin ? new Lookup(Resolution.AMBIGUOUS, List.copyOf(decls)) : Lookup.fromCandidates(decls);
            }
            if (builtin) {
                return Lookup.of(Resolution.BUILTIN);
            }
        }
        return Lookup.of(Resolution.UNRESOLVED);
    }

    Lookup lookupClass(String fqn) {
        List<PhpDeclaration> decls = classes.getOrDefault(lower(fqn), List.of());
        boolean builtin = builtins.isClass(fqn);
        if (!decls.isEmpty()) {
            return builtin ? new Lookup(Resolution.AMBIGUOUS, List.copyOf(decls)) : Lookup.fromCandidates(decls);
        }
        return Lookup.of(builtin ? Resolution.BUILTIN : Resolution.UNRESOLVED);
    }

    private Lookup parentsOf(PhpDeclaration cls) {
        if (cls == null) {
            return Lookup.of(Resolution.UNRESOLVED);
        }
        for (PhpInheritance h : edges.getOrDefault(cls, List.of())) {
            if (h.kind == InheritanceKind.EXTENDS) {
                return new Lookup(h.resolution, List.copyOf(h.parents));
            }
        }
        return Lookup.of(Resolution.UNRESOLVED);
    }

    private Lookup resolveMember(PhpReference r) {
        DeclarationKind mk = memberKindOf(r.kind);
        String key = memberKey(mk, r.name);
        switch (r.scope) {
            case THIS, SELF, STATIC, PARENT, NAMED_CLASS, TYPED_VARIABLE -> {
                List<PhpDeclaration> starts;
                Resolution startResolution;
                switch (r.scope) {
                    case THIS, SELF, STATIC -> {
                        if (r.classContext == null) {
                            return byName(r, key, mk);
                        }
                        starts = List.of(r.classContext);
                        startResolution = Resolution.RESOLVED;
                    }
                    case PARENT -> {
                        Lookup p = parentsOf(r.classContext);
                        starts = p.targets;
                        startResolution = p.resolution;
                    }
                    default -> {
                        Lookup c = lookupClass(r.scopeClass);
                        starts = c.targets;
                        startResolution = c.resolution;
                    }
                }
                if (starts.isEmpty()) {
                    if (startResolution == Resolution.BUILTIN) {
                        PhpBuiltins.ClassInfo bi = builtins.clazz(r.scope == PhpReference.ScopeKind.PARENT
                                ? firstParentName(r.classContext) : r.scopeClass);
                        return bi != null && PhpBuiltins.has(bi, r.kind, r.name, lower(r.name))
                                ? Lookup.of(Resolution.BUILTIN) : Lookup.of(Resolution.UNRESOLVED);
                    }
                    return Lookup.of(Resolution.UNRESOLVED);
                }
                LinkedHashSet<PhpDeclaration> found = new LinkedHashSet<>();
                boolean builtinHit = false;
                boolean magic = false;
                for (PhpDeclaration s : starts) {
                    MemberSearch ms = findMember(s, key, mk, r.kind, r.name);
                    found.addAll(ms.found);
                    builtinHit |= ms.builtin;
                    magic |= ms.magic;
                }
                boolean lateBound = r.scope == PhpReference.ScopeKind.THIS || r.scope == PhpReference.ScopeKind.STATIC
                        || r.scope == PhpReference.ScopeKind.TYPED_VARIABLE;
                if (lateBound && mk == DeclarationKind.METHOD) {
                    for (PhpDeclaration s : starts) {
                        for (PhpDeclaration d : descendants(s)) {
                            found.addAll(ownMembers.getOrDefault(d, Map.of()).getOrDefault(key, List.of()));
                        }
                    }
                }
                if (!found.isEmpty()) {
                    boolean certain = startResolution == Resolution.RESOLVED && found.size() == 1;
                    return new Lookup(certain ? Resolution.RESOLVED : Resolution.AMBIGUOUS, List.copyOf(found));
                }
                if (builtinHit) {
                    return Lookup.of(Resolution.BUILTIN);
                }
                if (magic) {
                    return Lookup.of(Resolution.DYNAMIC);
                }
                return Lookup.of(Resolution.UNRESOLVED);
            }
            default -> {
                return byName(r, key, mk);
            }
        }
    }

    /** Receiver class unknown: every repository member with the name is a candidate. */
    private Lookup byName(PhpReference r, String key, DeclarationKind mk) {
        List<PhpDeclaration> cands = membersByName.getOrDefault(mk, Map.of()).getOrDefault(key, List.of());
        if (!cands.isEmpty()) {
            return new Lookup(Resolution.AMBIGUOUS, List.copyOf(cands));
        }
        return Lookup.of(builtins.anyClassHas(r.kind, r.name) ? Resolution.BUILTIN : Resolution.UNRESOLVED);
    }

    private record MemberSearch(List<PhpDeclaration> found, boolean builtin, boolean magic) {}

    /**
     * Searches a class and its ancestors in PHP's order: own members, used traits, parent chain,
     * then interfaces (for constants and abstract method declarations).
     */
    private MemberSearch findMember(PhpDeclaration start, String key, DeclarationKind mk, ReferenceKind rk, String name) {
        Deque<PhpDeclaration> queue = new ArrayDeque<>();
        Set<PhpDeclaration> seen = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        queue.add(start);
        boolean builtin = false;
        boolean magic = false;
        List<PhpDeclaration> interfaces = new ArrayList<>();
        while (!queue.isEmpty()) {
            PhpDeclaration c = queue.poll();
            if (!seen.add(c)) {
                continue;
            }
            List<PhpDeclaration> own = ownMembers.getOrDefault(c, Map.of()).getOrDefault(key, List.of());
            if (!own.isEmpty()) {
                return new MemberSearch(own, false, false);
            }
            Map<String, List<PhpDeclaration>> members = ownMembers.getOrDefault(c, Map.of());
            if (mk == DeclarationKind.METHOD && (members.containsKey("m:__call") || members.containsKey("m:__callstatic"))) {
                magic = true;
            }
            if (mk == DeclarationKind.PROPERTY && members.containsKey("m:__get")) {
                magic = true;
            }
            for (PhpInheritance h : edges.getOrDefault(c, List.of())) {
                if (h.kind == InheritanceKind.USES_TRAIT) {
                    for (PhpDeclaration t : h.parents) {
                        queue.addFirst(t); // trait members take precedence over inherited ones
                    }
                }
            }
            for (PhpInheritance h : edges.getOrDefault(c, List.of())) {
                if (h.kind == InheritanceKind.EXTENDS && c.kind() == DeclarationKind.CLASS) {
                    if (h.parents.isEmpty()) {
                        PhpBuiltins.ClassInfo bi = builtins.clazz(h.parentName);
                        if (bi != null && PhpBuiltins.has(bi, rk, name, lower(name))) {
                            builtin = true;
                        }
                    }
                    queue.addAll(h.parents);
                } else if (h.kind == InheritanceKind.IMPLEMENTS
                        || (h.kind == InheritanceKind.EXTENDS && c.kind() == DeclarationKind.INTERFACE)) {
                    if (h.parents.isEmpty()) {
                        PhpBuiltins.ClassInfo bi = builtins.clazz(h.parentName);
                        if (bi != null && PhpBuiltins.has(bi, rk, name, lower(name))) {
                            builtin = true;
                        }
                    }
                    interfaces.addAll(h.parents);
                }
            }
        }
        for (PhpDeclaration i : interfaces) {
            MemberSearch ms = findMember(i, key, mk, rk, name);
            if (!ms.found.isEmpty()) {
                return ms;
            }
            builtin |= ms.builtin;
        }
        return new MemberSearch(List.of(), builtin, magic);
    }

    /** Transitive subclasses and implementers. */
    private List<PhpDeclaration> descendants(PhpDeclaration cls) {
        List<PhpDeclaration> out = new ArrayList<>();
        Set<PhpDeclaration> seen = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        Deque<PhpDeclaration> queue = new ArrayDeque<>(children.getOrDefault(cls, List.of()));
        while (!queue.isEmpty()) {
            PhpDeclaration d = queue.poll();
            if (d != cls && seen.add(d)) {
                out.add(d);
                queue.addAll(children.getOrDefault(d, List.of()));
            }
        }
        return out;
    }

    private String firstParentName(PhpDeclaration cls) {
        for (PhpInheritance h : edges.getOrDefault(cls, List.of())) {
            if (h.kind == InheritanceKind.EXTENDS) {
                return h.parentName;
            }
        }
        return "";
    }

    private static String lower(String s) {
        return s.toLowerCase(Locale.ROOT);
    }
}
