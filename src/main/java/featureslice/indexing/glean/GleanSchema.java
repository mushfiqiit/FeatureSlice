package featureslice.indexing.glean;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** The bundled Glean schema for PHP facts ({@code fsphp.1}). */
public final class GleanSchema {
    public static final String NAME = "fsphp";
    public static final int VERSION = 1;
    static final String RESOURCE_DIR = "featureslice/indexing/glean/schema/";
    static final List<String> FILES = List.of("fsphp.angle", "all.angle");

    private GleanSchema() {}

    /** Versioned predicate name, e.g. {@code fsphp.Declaration.1}. */
    public static String predicate(String name) {
        return NAME + "." + name + "." + VERSION;
    }

    /** Copies the schema files into {@code dir} (which becomes the {@code --schema} directory). */
    public static Path writeTo(Path dir) throws IOException {
        Files.createDirectories(dir);
        for (String f : FILES) {
            try (InputStream in = GleanSchema.class.getClassLoader().getResourceAsStream(RESOURCE_DIR + f)) {
                if (in == null) {
                    throw new IOException("Missing resource " + RESOURCE_DIR + f);
                }
                Files.write(dir.resolve(f), in.readAllBytes());
            }
        }
        return dir;
    }
}
