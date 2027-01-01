package featureslice.indexing.php;

/**
 * An include/require expression.
 *
 * @param file       including file
 * @param kind       include kind
 * @param expression the path expression's source text
 * @param location   source range
 * @param enclosing  enclosing declaration, or null at file level
 * @param resolution RESOLVED if the path was evaluated statically to an existing repository file,
 *                   UNRESOLVED if it was evaluated but names no repository file, DYNAMIC otherwise
 * @param target     resolved repository-relative path, or null
 */
public record PhpInclude(String file, IncludeKind kind, String expression, SourceLocation location,
                         PhpDeclaration enclosing, Resolution resolution, String target) {}
