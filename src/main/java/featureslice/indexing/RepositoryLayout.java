package featureslice.indexing;

import featureslice.indexing.php.FileCategory;

import java.util.Optional;

/** Target-specific knowledge the language-neutral indexing pipeline needs. */
public interface RepositoryLayout {
    /** Role of a repository-relative path (source, test, config, documentation, asset, other). */
    FileCategory category(String path);

    /** Whether the path should be parsed as PHP. */
    default boolean isPhp(String path) {
        return path.endsWith(".php");
    }

    /**
     * Static evaluation of a target-specific path-building call inside an include expression, e.g.
     * HotCRP's {@code SiteLoader::resolve("lib/base.php")}. Returns the repository-relative path the
     * call yields for the given literal argument, if this layout knows the call.
     *
     * @param lowerClass  lower-cased class name of a static call, or null for a function call
     * @param lowerMethod lower-cased method or function name
     * @param argument    the single string-literal argument
     */
    default Optional<String> evaluatePathCall(String lowerClass, String lowerMethod, String argument) {
        return Optional.empty();
    }

    /**
     * Static evaluation of a target-specific static property holding a directory inside an include
     * expression, e.g. HotCRP's {@code SiteLoader::$root} (the repository root, {@code ""}).
     */
    default Optional<String> evaluatePathProperty(String lowerClass, String property) {
        return Optional.empty();
    }
}
