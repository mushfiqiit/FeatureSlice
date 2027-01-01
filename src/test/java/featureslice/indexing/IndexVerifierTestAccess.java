package featureslice.indexing;

/** Exposes package-private helpers of {@link IndexVerifier} to tests in other packages. */
public final class IndexVerifierTestAccess {
    private IndexVerifierTestAccess() {}

    public static String strip(String line) {
        return IndexVerifier.stripPhpLineComment(line);
    }
}
