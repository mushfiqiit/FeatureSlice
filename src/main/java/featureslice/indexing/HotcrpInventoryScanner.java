package featureslice.indexing;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Builds a {@link RepositoryInventory} by reading (never writing) a HotCRP checkout. */
public final class HotcrpInventoryScanner {
    private static final Pattern MAP_ENTRY = Pattern.compile("\"((?:[^\"\\\\]|\\\\.)+)\"\\s*=>\\s*\"([^\"]+)\"");
    private static final Pattern SUFFIX_ENTRY =
            Pattern.compile("\"([^\"]+)\"\\s*=>\\s*\\[\\s*\"([^\"]*)\"\\s*,\\s*\"([^\"]+)\"\\s*]");
    private static final Pattern INIT_REQUIRE =
            Pattern.compile("^require_once\\((?:SiteLoader::resolve\\()?\"([^\"]+)\"\\)", Pattern.MULTILINE);

    private HotcrpInventoryScanner() {}

    public static RepositoryInventory scan(Path root) throws IOException {
        Path siteloader = root.resolve("src/siteloader.php");
        String sl = Files.readString(siteloader);
        return new RepositoryInventory(
                root.toAbsolutePath().normalize().toString(),
                countPhpFiles(root),
                classMap(section(sl, "static $map", "];")),
                suffixMap(section(sl, "static $suffix_map", "];")),
                bootstrapIncludes(Files.readString(root.resolve("src/init.php"))),
                listFiles(root.resolve("etc"), "*.json"),
                listFiles(root.resolve("test"), "t_*.php"),
                countOccurrences(Files.readString(root.resolve("src/schema.sql")), "CREATE TABLE"));
    }

    static String section(String text, String start, String end) {
        int i = text.indexOf(start);
        if (i < 0) {
            return "";
        }
        int j = text.indexOf(end, i);
        return j < 0 ? text.substring(i) : text.substring(i, j);
    }

    static Map<String, String> classMap(String section) {
        Map<String, String> m = new LinkedHashMap<>();
        Matcher mm = MAP_ENTRY.matcher(section);
        while (mm.find()) {
            m.put(mm.group(1).replace("\\\\", "\\"), mm.group(2));
        }
        return m;
    }

    static Map<String, List<String>> suffixMap(String section) {
        Map<String, List<String>> m = new LinkedHashMap<>();
        Matcher mm = SUFFIX_ENTRY.matcher(section);
        while (mm.find()) {
            m.put(mm.group(1), List.of(mm.group(2), mm.group(3)));
        }
        return m;
    }

    static List<String> bootstrapIncludes(String initPhp) {
        List<String> out = new ArrayList<>();
        Matcher m = INIT_REQUIRE.matcher(initPhp);
        while (m.find()) {
            String f = m.group(1);
            out.add(f.contains("/") ? f : "src/" + f);
        }
        return out;
    }

    private static Map<String, Integer> countPhpFiles(Path root) throws IOException {
        Map<String, Integer> counts = new TreeMap<>();
        try (Stream<Path> s = Files.walk(root)) {
            s.filter(p -> p.toString().endsWith(".php") && Files.isRegularFile(p))
             .map(root::relativize)
             .filter(p -> !p.startsWith(".git"))
             .forEach(p -> counts.merge(p.getNameCount() == 1 ? "." : p.getName(0).toString(), 1, Integer::sum));
        }
        return counts;
    }

    private static List<String> listFiles(Path dir, String glob) throws IOException {
        List<String> out = new ArrayList<>();
        if (!Files.isDirectory(dir)) {
            return out;
        }
        try (var ds = Files.newDirectoryStream(dir, glob)) {
            ds.forEach(p -> out.add(p.getFileName().toString()));
        }
        out.sort(null);
        return out;
    }

    private static int countOccurrences(String text, String needle) {
        int n = 0;
        for (int i = text.indexOf(needle); i >= 0; i = text.indexOf(needle, i + needle.length())) {
            n++;
        }
        return n;
    }
}
