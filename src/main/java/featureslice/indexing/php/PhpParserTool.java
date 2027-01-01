package featureslice.indexing.php;

import featureslice.validation.ProcessResult;
import featureslice.validation.ProcessRunner;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * The pinned nikic/PHP-Parser checkout used by {@link NikicPhpAstParser}. It lives next to the
 * target checkouts ({@code upstream/php-parser}) and, like them, is never modified.
 */
public final class PhpParserTool {
    public static final String REPOSITORY = "https://github.com/nikic/PHP-Parser.git";
    public static final String TAG = "v5.10.0";
    public static final String COMMIT = "95d3450d7b8421795182fb4e310aa3c949423fa7";
    public static final Path DEFAULT_DIR = Path.of("upstream/php-parser");

    private final Path root;

    public PhpParserTool(Path root) {
        this.root = root.toAbsolutePath().normalize();
    }

    public Path root() {
        return root;
    }

    public String description() {
        return "nikic/PHP-Parser " + TAG + " @ " + COMMIT;
    }

    /** Clones the pinned version if missing; fails if an existing checkout is at another commit or modified. */
    public void ensure() throws IOException {
        if (!Files.exists(root)) {
            Files.createDirectories(root.getParent());
            git(root.getParent(), "clone", "--quiet", "--no-checkout", REPOSITORY, root.toString());
            git(root, "checkout", "--quiet", "--detach", COMMIT);
        }
        verify();
    }

    public void verify() throws IOException {
        if (!Files.isRegularFile(root.resolve("lib/PhpParser/ParserFactory.php"))) {
            throw new IOException("Not a PHP-Parser checkout: " + root + " (run: featureslice index setup)");
        }
        String head = git(root, "rev-parse", "HEAD").trim();
        if (!head.equals(COMMIT)) {
            throw new IOException("PHP-Parser checkout at " + head + ", expected " + TAG + " = " + COMMIT);
        }
        String status = git(root, "status", "--porcelain", "--ignored", "--untracked-files=all");
        if (!status.isBlank()) {
            throw new IOException("PHP-Parser checkout is modified: " + status.trim());
        }
    }

    private static String git(Path dir, String... args) throws IOException {
        List<String> cmd = new java.util.ArrayList<>(List.of("git", "-C", dir.toString()));
        cmd.addAll(List.of(args));
        ProcessResult r = ProcessRunner.run(cmd, null);
        if (!r.succeeded()) {
            throw new IOException(String.join(" ", cmd) + " failed: " + r.stderr().trim());
        }
        return r.stdout();
    }
}
