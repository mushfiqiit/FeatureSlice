package featureslice.model;

import java.nio.file.Path;
import java.util.List;

/**
 * Result of verifying an original checkout.
 *
 * @param path          checkout location
 * @param exists        whether a Git work tree exists there
 * @param head          commit checked out, or empty if none
 * @param pinnedCommit  commit the target descriptor pins
 * @param dirtyEntries  {@code git status --porcelain --ignored} lines (modified, untracked or ignored files)
 */
public record CheckoutStatus(Path path, boolean exists, String head, String pinnedCommit, List<String> dirtyEntries) {

    public CheckoutStatus {
        dirtyEntries = List.copyOf(dirtyEntries);
    }

    public boolean commitMatches() {
        return exists && head.equals(pinnedCommit);
    }

    public boolean pristine() {
        return exists && dirtyEntries.isEmpty();
    }

    public boolean ok() {
        return commitMatches() && pristine();
    }
}
