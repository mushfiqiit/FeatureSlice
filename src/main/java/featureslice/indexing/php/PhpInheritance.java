package featureslice.indexing.php;

import java.util.ArrayList;
import java.util.List;

/** {@code extends}, {@code implements} or {@code use Trait} edge; parents are filled in by the resolver. */
public final class PhpInheritance {
    public final PhpDeclaration child;
    public final InheritanceKind kind;
    public final String parentName;
    public final SourceLocation location;
    public Resolution resolution;
    public final List<PhpDeclaration> parents = new ArrayList<>();

    public PhpInheritance(PhpDeclaration child, InheritanceKind kind, String parentName, SourceLocation location) {
        this.child = child;
        this.kind = kind;
        this.parentName = parentName;
        this.location = location;
    }

    @Override
    public String toString() {
        return child.qname() + " " + kind + " " + parentName + (resolution == null ? "" : " " + resolution);
    }
}
