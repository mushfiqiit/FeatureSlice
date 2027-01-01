package featureslice.indexing.glean;

import java.nio.file.Path;
import java.util.List;

/**
 * How the {@code glean} executable is started: natively, or inside a container. A launcher turns a
 * glean argument list plus the host directories it touches into a concrete command line, and maps
 * host paths to the paths glean sees.
 */
public interface GleanLauncher {
    /**
     * @param gleanArgs arguments after the executable name (host paths already mapped with {@link #path})
     * @param mounts    host directories glean must be able to read or write
     */
    List<String> command(List<String> gleanArgs, List<Path> mounts);

    /** The path under which glean sees a host path. */
    String path(Path hostPath);

    /** Human-readable identity recorded in index provenance (binary path, or image digest). */
    String description();
}
