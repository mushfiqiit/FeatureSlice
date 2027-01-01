package featureslice.hotcrp;

import featureslice.model.CheckoutStatus;
import featureslice.validation.ProcessResult;
import featureslice.validation.ProcessRunner;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * An original HotCRP checkout. Verification is read-only; it runs only {@code git rev-parse} and
 * {@code git status}.
 */
public final class HotcrpCheckout {
    private final Path root;

    public HotcrpCheckout(Path root) {
        this.root = root.toAbsolutePath().normalize();
    }

    public Path root() {
        return root;
    }

    public CheckoutStatus verify(String pinnedCommit) throws IOException {
        if (!Files.exists(root.resolve(".git"))) {
            return new CheckoutStatus(root, false, "", pinnedCommit, List.of());
        }
        String head = git(root, "rev-parse", "HEAD").trim();
        String status = git(root, "status", "--porcelain", "--ignored", "--untracked-files=all");
        List<String> dirty = status.lines().filter(l -> !l.isBlank()).toList();
        return new CheckoutStatus(root, true, head, pinnedCommit, dirty);
    }

    /** Outcome of {@link #fetch}. */
    public enum FetchOutcome { CLONED, ALREADY_PINNED, SYNCED }

    /**
     * Ensures the checkout exists at {@code commit}.
     *
     * <ul>
     *   <li>missing: clone {@code source} (URL or local path) and check out {@code commit} detached;</li>
     *   <li>already at {@code commit}: do nothing;</li>
     *   <li>at another commit: only with {@code sync}, and only if pristine, fetch from {@code source}
     *       and check out {@code commit} detached. Otherwise fail.</li>
     * </ul>
     */
    public FetchOutcome fetch(String source, String commit, boolean sync) throws IOException {
        if (!Files.exists(root)) {
            Files.createDirectories(root.getParent());
            git(root.getParent(), "clone", "--quiet", "--no-checkout", source, root.toString());
            git(root, "checkout", "--quiet", "--detach", commit);
            return FetchOutcome.CLONED;
        }
        CheckoutStatus st = verify(commit);
        if (!st.exists()) {
            throw new IOException(root + " exists but is not a Git checkout");
        }
        if (st.commitMatches()) {
            return FetchOutcome.ALREADY_PINNED;
        }
        if (!sync) {
            throw new IOException("Checkout is at " + st.head() + ", pinned commit is " + commit
                    + "; rerun with --sync to move it (pristine checkouts only)");
        }
        if (!st.pristine()) {
            throw new IOException("Refusing to sync a modified checkout: " + st.dirtyEntries());
        }
        git(root, "fetch", "--quiet", source);
        git(root, "checkout", "--quiet", "--detach", commit);
        return FetchOutcome.SYNCED;
    }

    static String git(Path dir, String... args) throws IOException {
        List<String> cmd = new ArrayList<>();
        cmd.add("git");
        cmd.add("-C");
        cmd.add(dir.toString());
        cmd.addAll(List.of(args));
        ProcessResult r = ProcessRunner.run(cmd, null);
        if (!r.succeeded()) {
            throw new IOException(String.join(" ", cmd) + " failed (exit " + r.exitCode() + "): " + r.stderr().trim());
        }
        return r.stdout();
    }
}
