package featureslice.model;

/**
 * Identifies a file in an original checkout at a given commit.
 *
 * @param repository repository URL
 * @param commit     commit hash
 * @param path       path relative to the checkout root
 * @param sha256     content hash of the file as read from the checkout
 */
public record SourceFileRecord(String repository, String commit, String path, String sha256) {}
