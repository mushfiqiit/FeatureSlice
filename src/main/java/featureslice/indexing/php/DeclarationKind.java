package featureslice.indexing.php;

/** Kind of declared symbol (schema {@code fsphp.DeclarationKind}). Order matches the Glean schema enum (written as the ordinal). */
public enum DeclarationKind {
    CLASS,
    INTERFACE,
    TRAIT,
    ENUM,
    FUNCTION,
    METHOD,
    PROPERTY,
    CLASS_CONSTANT,
    CONSTANT,
    ENUM_CASE;

    /** Glean JSON encoding of this value. */
    public int glean() {
        return ordinal();
    }
}
