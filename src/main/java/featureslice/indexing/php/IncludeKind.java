package featureslice.indexing.php;

/** Kind of include expression (schema {@code fsphp.IncludeKind}); PHP-Parser's Expr_Include type minus one. Order matches the Glean schema enum (written as the ordinal). */
public enum IncludeKind {
    INCLUDE,
    INCLUDE_ONCE,
    REQUIRE,
    REQUIRE_ONCE;

    /** Glean JSON encoding of this value. */
    public int glean() {
        return ordinal();
    }
}
