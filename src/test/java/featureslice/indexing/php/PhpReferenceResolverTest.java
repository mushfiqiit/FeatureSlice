package featureslice.indexing.php;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PhpReferenceResolverTest {
    static final PhpBuiltins BUILTINS = new PhpBuiltins("8.x", Set.of("strlen", "str_starts_with"),
            Set.of("PHP_EOL"), Map.of("exception", new PhpBuiltins.ClassInfo("Exception",
                    Set.of("getmessage"), Set.of("message"), Set.of())));

    static SourceLocation at(int line) {
        return new SourceLocation("f.php", line, 1, line, 10);
    }

    static PhpDeclaration decl(FileFacts f, String qname, String name, DeclarationKind kind, PhpDeclaration container) {
        PhpDeclaration d = new PhpDeclaration(qname, name, kind, at(1), container, List.of());
        f.declarations.add(d);
        return d;
    }

    static PhpReference ref(FileFacts f, ReferenceKind kind, List<String> cands, String name,
                            PhpDeclaration cls, PhpReference.ScopeKind scope, String scopeClass, boolean dynamic) {
        PhpReference r = new PhpReference(kind, cands, name, "", at(5), null, cls, scope, scopeClass, dynamic);
        f.references.add(r);
        return r;
    }

    static FileFacts file() {
        return new FileFacts("f.php", "0", 1, 1, FileCategory.SOURCE, 0);
    }

    @Test
    void functionsResolveWithNamespaceFallbackAndBuiltins() {
        FileFacts f = file();
        PhpDeclaration helper = decl(f, "helper", "helper", DeclarationKind.FUNCTION, null);
        decl(f, "dup", "dup", DeclarationKind.FUNCTION, null);
        decl(f, "dup", "dup", DeclarationKind.FUNCTION, null);
        decl(f, "str_starts_with", "str_starts_with", DeclarationKind.FUNCTION, null); // polyfill
        PhpReference r1 = ref(f, ReferenceKind.FUNCTION_CALL, List.of("NS\\helper", "helper"), "NS\\helper", null,
                PhpReference.ScopeKind.NONE, null, false);
        PhpReference r2 = ref(f, ReferenceKind.FUNCTION_CALL, List.of("strlen"), "strlen", null,
                PhpReference.ScopeKind.NONE, null, false);
        PhpReference r3 = ref(f, ReferenceKind.FUNCTION_CALL, List.of("dup"), "dup", null,
                PhpReference.ScopeKind.NONE, null, false);
        PhpReference r4 = ref(f, ReferenceKind.FUNCTION_CALL, List.of("nowhere"), "nowhere", null,
                PhpReference.ScopeKind.NONE, null, false);
        PhpReference r5 = ref(f, ReferenceKind.FUNCTION_CALL, List.of(), "", null,
                PhpReference.ScopeKind.NONE, null, true);
        PhpReference r6 = ref(f, ReferenceKind.FUNCTION_CALL, List.of("str_starts_with"), "str_starts_with", null,
                PhpReference.ScopeKind.NONE, null, false);
        new PhpReferenceResolver(BUILTINS).resolve(List.of(f));
        assertEquals(Resolution.RESOLVED, r1.resolution);
        assertEquals(List.of(helper), r1.targets);
        assertEquals(Resolution.BUILTIN, r2.resolution);
        assertEquals(Resolution.AMBIGUOUS, r3.resolution);
        assertEquals(2, r3.targets.size());
        assertEquals(Resolution.UNRESOLVED, r4.resolution);
        assertEquals(Resolution.DYNAMIC, r5.resolution);
        assertEquals(Resolution.AMBIGUOUS, r6.resolution, "repository polyfill of a built-in is runtime-dependent");
    }

    @Test
    void methodsFollowHierarchyTraitsAndLateBinding() {
        FileFacts f = file();
        PhpDeclaration base = decl(f, "Base", "Base", DeclarationKind.CLASS, null);
        PhpDeclaration baseRun = decl(f, "Base::run", "run", DeclarationKind.METHOD, base);
        PhpDeclaration baseOnly = decl(f, "Base::only", "only", DeclarationKind.METHOD, base);
        PhpDeclaration trait = decl(f, "T", "T", DeclarationKind.TRAIT, null);
        PhpDeclaration traitM = decl(f, "T::fromTrait", "fromTrait", DeclarationKind.METHOD, trait);
        PhpDeclaration child = decl(f, "Child", "Child", DeclarationKind.CLASS, null);
        PhpDeclaration childRun = decl(f, "Child::run", "run", DeclarationKind.METHOD, child);
        f.inheritances.add(new PhpInheritance(child, InheritanceKind.EXTENDS, "Base", at(2)));
        f.inheritances.add(new PhpInheritance(child, InheritanceKind.USES_TRAIT, "T", at(3)));

        PhpReference thisRunInBase = ref(f, ReferenceKind.METHOD_CALL, List.of("run"), "RUN", base,
                PhpReference.ScopeKind.THIS, null, false);
        PhpReference thisOnlyInChild = ref(f, ReferenceKind.METHOD_CALL, List.of("only"), "only", child,
                PhpReference.ScopeKind.THIS, null, false);
        PhpReference selfRunInBase = ref(f, ReferenceKind.STATIC_CALL, List.of("run"), "run", base,
                PhpReference.ScopeKind.SELF, null, false);
        PhpReference parentRun = ref(f, ReferenceKind.STATIC_CALL, List.of("run"), "run", child,
                PhpReference.ScopeKind.PARENT, null, false);
        PhpReference traitCall = ref(f, ReferenceKind.METHOD_CALL, List.of("fromTrait"), "fromTrait", child,
                PhpReference.ScopeKind.THIS, null, false);
        PhpReference unknownRecv = ref(f, ReferenceKind.METHOD_CALL, List.of("run"), "run", null,
                PhpReference.ScopeKind.UNKNOWN, null, false);
        PhpReference typed = ref(f, ReferenceKind.METHOD_CALL, List.of("only"), "only", null,
                PhpReference.ScopeKind.TYPED_VARIABLE, "Child", false);
        new PhpReferenceResolver(BUILTINS).resolve(List.of(f));

        assertEquals(Resolution.AMBIGUOUS, thisRunInBase.resolution, "Child overrides run(): late binding");
        assertEquals(List.of(baseRun, childRun), thisRunInBase.targets);
        assertEquals(Resolution.RESOLVED, thisOnlyInChild.resolution);
        assertEquals(List.of(baseOnly), thisOnlyInChild.targets);
        assertEquals(Resolution.RESOLVED, selfRunInBase.resolution, "self:: is statically bound");
        assertEquals(List.of(baseRun), selfRunInBase.targets);
        assertEquals(List.of(baseRun), parentRun.targets);
        assertEquals(Resolution.RESOLVED, traitCall.resolution);
        assertEquals(List.of(traitM), traitCall.targets);
        assertEquals(Resolution.AMBIGUOUS, unknownRecv.resolution);
        assertEquals(Resolution.RESOLVED, typed.resolution);
    }

    @Test
    void builtinParentsMagicMethodsAndClasses() {
        FileFacts f = file();
        PhpDeclaration err = decl(f, "MyError", "MyError", DeclarationKind.CLASS, null);
        f.inheritances.add(new PhpInheritance(err, InheritanceKind.EXTENDS, "Exception", at(2)));
        PhpDeclaration magic = decl(f, "Magic", "Magic", DeclarationKind.CLASS, null);
        decl(f, "Magic::__call", "__call", DeclarationKind.METHOD, magic);
        PhpReference inherited = ref(f, ReferenceKind.METHOD_CALL, List.of("getMessage"), "getMessage", err,
                PhpReference.ScopeKind.THIS, null, false);
        PhpReference viaMagic = ref(f, ReferenceKind.METHOD_CALL, List.of("anything"), "anything", magic,
                PhpReference.ScopeKind.THIS, null, false);
        PhpReference newBuiltin = ref(f, ReferenceKind.INSTANTIATION, List.of("Exception"), "Exception", null,
                PhpReference.ScopeKind.NAMED_CLASS, "Exception", false);
        PhpReference newMissing = ref(f, ReferenceKind.INSTANTIATION, List.of("Vendor\\Thing"), "Vendor\\Thing", null,
                PhpReference.ScopeKind.NAMED_CLASS, "Vendor\\Thing", false);
        PhpReference newSelf = ref(f, ReferenceKind.INSTANTIATION, List.of(), "self", magic,
                PhpReference.ScopeKind.SELF, null, false);
        new PhpReferenceResolver(BUILTINS).resolve(List.of(f));
        assertEquals(Resolution.BUILTIN, f.inheritances.get(0).resolution);
        assertEquals(Resolution.BUILTIN, inherited.resolution);
        assertEquals(Resolution.DYNAMIC, viaMagic.resolution);
        assertEquals(Resolution.BUILTIN, newBuiltin.resolution);
        assertEquals(Resolution.UNRESOLVED, newMissing.resolution);
        assertEquals(List.of(magic), newSelf.targets);
    }
}
