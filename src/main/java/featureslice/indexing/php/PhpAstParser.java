package featureslice.indexing.php;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/**
 * Produces syntax trees for PHP files. The trees are PHP-Parser-shaped JSON; all symbol extraction
 * and fact construction happen in Java ({@link PhpFactExtractor}).
 */
public interface PhpAstParser {
    /**
     * Parses {@code paths} (relative to {@code sourceRoot}); intermediate files go to {@code workDir}.
     * The returned run reads each tree on demand.
     */
    ParseRun parse(Path sourceRoot, List<String> paths, Path workDir) throws IOException;

    /** Parser identity recorded in index provenance (e.g. {@code nikic/PHP-Parser v5.10.0 @ <commit>}). */
    String description();

    /** A completed parse of a list of files. */
    interface ParseRun {
        int size();

        FileAst read(int index) throws IOException;
    }
}
