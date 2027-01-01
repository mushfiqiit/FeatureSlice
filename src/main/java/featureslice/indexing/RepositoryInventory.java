package featureslice.indexing;

import java.util.List;
import java.util.Map;

/**
 * Static facts about a HotCRP checkout, read without executing it.
 *
 * @param root                  checkout root
 * @param phpFilesByTopLevelDir PHP file counts keyed by top-level directory ({@code .} for root files)
 * @param autoloadClassMap      {@code SiteLoader::$map}: class → file, for classes not in a file named after them
 * @param autoloadSuffixMap     {@code SiteLoader::$suffix_map}: class-name suffix → [file prefix, directory]
 * @param bootstrapIncludes     files {@code src/init.php} requires at load time, in order
 * @param componentFiles        {@code etc/*.json} component (“Xt”) definition files
 * @param testClasses           {@code test/t_*.php} files
 * @param schemaTables          number of {@code CREATE TABLE} statements in {@code src/schema.sql}
 */
public record RepositoryInventory(
        String root,
        Map<String, Integer> phpFilesByTopLevelDir,
        Map<String, String> autoloadClassMap,
        Map<String, List<String>> autoloadSuffixMap,
        List<String> bootstrapIncludes,
        List<String> componentFiles,
        List<String> testClasses,
        int schemaTables) {}
