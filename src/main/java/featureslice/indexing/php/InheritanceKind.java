package featureslice.indexing.php;

/** Kind of inheritance edge (schema {@code fsphp.InheritanceKind}). Order matches the Glean schema enum (written as the ordinal). */
public enum InheritanceKind {
    EXTENDS,
    IMPLEMENTS,
    USES_TRAIT;

    /** Glean JSON encoding of this value. */
    public int glean() {
        return ordinal();
    }
}
