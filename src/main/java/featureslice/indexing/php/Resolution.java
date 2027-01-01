package featureslice.indexing.php;

/** How a reference was resolved (schema {@code fsphp.Resolution}). Order matches the Glean schema enum (written as the ordinal). */
public enum Resolution {
    RESOLVED,
    AMBIGUOUS,
    UNRESOLVED,
    BUILTIN,
    DYNAMIC;

    /** Glean JSON encoding of this value. */
    public int glean() {
        return ordinal();
    }
}
