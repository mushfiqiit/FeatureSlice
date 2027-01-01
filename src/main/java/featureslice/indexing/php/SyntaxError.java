package featureslice.indexing.php;

/** A parse error reported by a {@link PhpSourceParser} (1-based line, 0-based column). */
public record SyntaxError(int line, int column, String message) {}
