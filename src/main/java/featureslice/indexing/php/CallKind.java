package featureslice.indexing.php;

/** Kind of call (schema {@code fsphp.CallKind}). Order matches the Glean schema enum (written as the ordinal). */
public enum CallKind {
    FUNCTION,
    METHOD,
    STATIC;

    /** Glean JSON encoding of this value. */
    public int glean() {
        return ordinal();
    }
}
