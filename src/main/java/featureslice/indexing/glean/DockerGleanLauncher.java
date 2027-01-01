package featureslice.indexing.glean;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * Runs {@code glean} inside a container image ({@code docker run --rm}). Each host directory is
 * bind-mounted at the same absolute path, so host and container paths coincide.
 *
 * <p>Glean supports Linux only; on macOS this is how a real Glean binary is run.
 */
public final class DockerGleanLauncher implements GleanLauncher {
    private final String docker;
    private final String image;
    private final String platform;

    /**
     * @param docker   docker executable
     * @param image    image reference, preferably pinned by digest ({@code repo@sha256:...})
     * @param platform e.g. {@code linux/amd64}, or null for the default
     */
    public DockerGleanLauncher(String docker, String image, String platform) {
        this.docker = docker;
        this.image = image;
        this.platform = platform;
    }

    @Override
    public List<String> command(List<String> gleanArgs, List<Path> mounts) {
        List<String> cmd = new ArrayList<>(List.of(docker, "run", "--rm", "-i"));
        if (platform != null) {
            cmd.add("--platform");
            cmd.add(platform);
        }
        for (Path m : new LinkedHashSet<>(mounts)) {
            String p = path(m);
            cmd.add("-v");
            cmd.add(p + ":" + p);
        }
        cmd.add("--entrypoint");
        cmd.add("glean");
        cmd.add(image);
        cmd.addAll(gleanArgs);
        return cmd;
    }

    @Override
    public String path(Path hostPath) {
        return hostPath.toAbsolutePath().normalize().toString();
    }

    @Override
    public String description() {
        return "docker:" + image + (platform == null ? "" : " (" + platform + ")");
    }
}
