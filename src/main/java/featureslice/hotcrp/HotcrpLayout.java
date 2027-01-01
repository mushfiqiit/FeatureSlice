package featureslice.hotcrp;

import featureslice.indexing.RepositoryLayout;
import featureslice.indexing.php.FileCategory;

import java.util.Optional;

/** HotCRP's repository conventions (see docs/hotcrp_investigation.md). */
public final class HotcrpLayout implements RepositoryLayout {
    @Override
    public FileCategory category(String path) {
        String name = path.substring(path.lastIndexOf('/') + 1);
        if (path.startsWith("test/")) {
            return FileCategory.TEST;
        }
        if (name.endsWith(".md") || path.startsWith("devel/manual/") || name.equals("LICENSE")
                || path.startsWith("devel/apidoc/")) {
            return FileCategory.DOCUMENTATION;
        }
        if (path.startsWith("etc/") || path.startsWith("conf/") || path.startsWith(".github/")
                || path.startsWith(".phan/") || name.endsWith(".json") || name.endsWith(".yml")
                || name.endsWith(".yaml") || name.startsWith(".")) {
            return FileCategory.CONFIG;
        }
        if (name.endsWith(".php") || name.endsWith(".sh") || path.startsWith("batch/")
                || name.equals("schema.sql")) {
            return FileCategory.SOURCE;
        }
        if (path.startsWith("scripts/") || path.startsWith("stylesheets/") || path.startsWith("images/")
                || path.startsWith("devel/d3/")) {
            return FileCategory.ASSET;
        }
        return FileCategory.OTHER;
    }

    /**
     * {@code SiteLoader::resolve($suffix)} (src/siteloader.php) returns {@code $suffix} if it is
     * absolute, else {@code SiteLoader::$root . "/" . $suffix}: a path relative to the repository root.
     */
    @Override
    public Optional<String> evaluatePathCall(String lowerClass, String lowerMethod, String argument) {
        if ("siteloader".equals(lowerClass) && ("resolve".equals(lowerMethod) || "find".equals(lowerMethod))
                && !argument.startsWith("/")) {
            return Optional.of(argument);
        }
        return Optional.empty();
    }

    /** {@code SiteLoader::$root} is the checkout root (set by {@code SiteLoader::set_root()}). */
    @Override
    public Optional<String> evaluatePathProperty(String lowerClass, String property) {
        return "siteloader".equals(lowerClass) && "root".equals(property) ? Optional.of("") : Optional.empty();
    }
}
