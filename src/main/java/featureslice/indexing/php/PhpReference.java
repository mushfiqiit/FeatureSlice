package featureslice.indexing.php;

import java.util.ArrayList;
import java.util.List;

/**
 * A reference to a symbol, as extracted from one file. The resolution fields are filled in by
 * {@link PhpReferenceResolver} once every file has been extracted.
 */
public final class PhpReference {
    /** How the target class is designated for member references. */
    public enum ScopeKind { NONE, NAMED_CLASS, SELF, STATIC, PARENT, THIS, TYPED_VARIABLE, UNKNOWN, DYNAMIC_CLASS }

    public final ReferenceKind kind;
    /** Candidate fully-qualified names in lookup order (PHP's namespace fallback); empty if dynamic. */
    public final List<String> candidates;
    /** The referenced name as written/qualified, e.g. {@code CsvParser}, {@code next_row}; "" if dynamic. */
    public final String name;
    public final String receiver;
    public final SourceLocation location;
    public final PhpDeclaration enclosing;
    /** Innermost enclosing class-like declaration (for self/static/parent/$this). */
    public final PhpDeclaration classContext;
    public final ScopeKind scope;
    /** Class name for NAMED_CLASS / TYPED_VARIABLE scopes. */
    public final String scopeClass;
    public final boolean dynamicName;

    // Call / instantiation details.
    public int argumentCount = -1;
    public boolean nullsafe;
    public PhpDeclaration anonymousClass;

    // Filled in by the resolver.
    public Resolution resolution;
    public final List<PhpDeclaration> targets = new ArrayList<>();

    public PhpReference(ReferenceKind kind, List<String> candidates, String name, String receiver,
                        SourceLocation location, PhpDeclaration enclosing, PhpDeclaration classContext,
                        ScopeKind scope, String scopeClass, boolean dynamicName) {
        this.kind = kind;
        this.candidates = List.copyOf(candidates);
        this.name = name;
        this.receiver = receiver;
        this.location = location;
        this.enclosing = enclosing;
        this.classContext = classContext;
        this.scope = scope;
        this.scopeClass = scopeClass;
        this.dynamicName = dynamicName;
    }

    public boolean isCall() {
        return kind == ReferenceKind.FUNCTION_CALL || kind == ReferenceKind.METHOD_CALL
                || kind == ReferenceKind.STATIC_CALL;
    }

    @Override
    public String toString() {
        return kind + " " + (receiver.isEmpty() ? "" : receiver + "->") + name + " @" + location
                + (resolution == null ? "" : " " + resolution + " " + targets.stream().map(PhpDeclaration::qname).toList());
    }
}
