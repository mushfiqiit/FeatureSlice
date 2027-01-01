package featureslice.retrieval;

import java.io.IOException;
import java.util.List;

/** Reads repository files exactly as they are at the indexed commit. */
public interface SourceCodeReader {
    /** Commit the reader serves. */
    String commit();

    /** Whole file as UTF-8 text. */
    String read(String path) throws IOException;

    /** Lines {@code startLine..endLine} (1-based, inclusive), without line terminators. */
    List<String> lines(String path, int startLine, int endLine) throws IOException;

    /** One line (1-based). */
    default String line(String path, int line) throws IOException {
        List<String> l = lines(path, line, line);
        return l.isEmpty() ? "" : l.get(0);
    }
}
