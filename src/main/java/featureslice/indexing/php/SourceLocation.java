package featureslice.indexing.php;

/**
 * Source range (schema {@code fsphp.Location}): 1-based lines; 1-based columns counted in bytes
 * within the line (exact for UTF-8 source); end inclusive.
 */
public record SourceLocation(String file, int startLine, int startColumn, int endLine, int endColumn) {
    @Override
    public String toString() {
        return file + ":" + startLine + ":" + startColumn;
    }
}
