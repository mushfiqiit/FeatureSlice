package featureslice.indexing.php;

/** Kind of symbol reference (schema {@code fsphp.ReferenceKind}). Order matches the Glean schema enum (written as the ordinal). */
public enum ReferenceKind {
    FUNCTION_CALL,
    METHOD_CALL,
    STATIC_CALL,
    INSTANTIATION,
    CLASS_REFERENCE,
    CONSTANT_FETCH,
    CLASS_CONSTANT_FETCH,
    PROPERTY_FETCH,
    STATIC_PROPERTY_FETCH;

    /** Glean JSON encoding of this value. */
    public int glean() {
        return ordinal();
    }
}
