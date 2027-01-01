package featureslice.indexing.php;

/** Role of a repository file (schema {@code fsphp.FileCategory}). Order matches the Glean schema enum (written as the ordinal). */
public enum FileCategory {
    SOURCE,
    TEST,
    CONFIG,
    DOCUMENTATION,
    ASSET,
    OTHER;

    /** Glean JSON encoding of this value. */
    public int glean() {
        return ordinal();
    }
}
