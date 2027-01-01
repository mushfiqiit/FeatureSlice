package featureslice.indexing.php;

import java.util.ArrayList;
import java.util.List;

/** Everything extracted from one file, before cross-file resolution. */
public final class FileFacts {
    public final String path;
    public final String sha256;
    public final int lines;
    public final long bytes;
    public final FileCategory category;
    public final int parseErrors;
    public final List<PhpDeclaration> declarations = new ArrayList<>();
    public final List<PhpReference> references = new ArrayList<>();
    public final List<PhpInheritance> inheritances = new ArrayList<>();
    public final List<PhpInclude> includes = new ArrayList<>();

    public FileFacts(String path, String sha256, int lines, long bytes, FileCategory category, int parseErrors) {
        this.path = path;
        this.sha256 = sha256;
        this.lines = lines;
        this.bytes = bytes;
        this.category = category;
        this.parseErrors = parseErrors;
    }
}
