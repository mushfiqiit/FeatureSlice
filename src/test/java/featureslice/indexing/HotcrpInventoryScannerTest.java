package featureslice.indexing;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HotcrpInventoryScannerTest {
    @Test
    void parsesSiteLoaderMaps() {
        String sl = """
                class SiteLoader {
                    static $map = [
                        "CsvParser" => "lib/csv.php",
                        "dmp\\\\diff_match_patch" => "lib/diff_match_patch.php"
                    ];
                    static $suffix_map = [
                        "_api.php" => ["api_", "src/api"],
                        "_batch.php" => ["", "batch"]
                    ];
                }
                """;
        assertEquals(Map.of("CsvParser", "lib/csv.php", "dmp\\diff_match_patch", "lib/diff_match_patch.php"),
                HotcrpInventoryScanner.classMap(HotcrpInventoryScanner.section(sl, "static $map", "];")));
        assertEquals(Map.of("_api.php", List.of("api_", "src/api"), "_batch.php", List.of("", "batch")),
                HotcrpInventoryScanner.suffixMap(HotcrpInventoryScanner.section(sl, "static $suffix_map", "];")));
    }

    @Test
    void parsesBootstrapIncludes() {
        String init = """
                require_once("siteloader.php");
                require_once(SiteLoader::resolve("lib/base.php"));
                    require_once("indented/ignored.php");
                """;
        assertEquals(List.of("src/siteloader.php", "lib/base.php"), HotcrpInventoryScanner.bootstrapIncludes(init));
    }
}
