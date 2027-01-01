package featureslice.indexing.glean;

/**
 * Parses launcher specifications: {@code native:/path/to/glean}, {@code docker:IMAGE[@sha256:...]},
 * or {@code docker-amd64:IMAGE} (forces {@code --platform linux/amd64}). The default comes from
 * {@code $FEATURESLICE_GLEAN}.
 */
public final class GleanLaunchers {
    public static final String ENV_VAR = "FEATURESLICE_GLEAN";

    private GleanLaunchers() {}

    public static GleanLauncher parse(String spec) {
        if (spec == null || spec.isBlank()) {
            throw new IllegalArgumentException("No Glean launcher configured: pass --glean or set $" + ENV_VAR
                    + " (native:/path/to/glean | docker:IMAGE | docker-amd64:IMAGE)");
        }
        int i = spec.indexOf(':');
        String kind = i < 0 ? "native" : spec.substring(0, i);
        String arg = i < 0 ? spec : spec.substring(i + 1);
        return switch (kind) {
            case "native" -> new NativeGleanLauncher(arg);
            case "docker" -> new DockerGleanLauncher("docker", arg, null);
            case "docker-amd64" -> new DockerGleanLauncher("docker", arg, "linux/amd64");
            default -> throw new IllegalArgumentException("Unknown Glean launcher kind: " + kind);
        };
    }

    /** {@code explicit}, else {@code $FEATURESLICE_GLEAN}; null if neither is set. */
    public static String configured(String explicit) {
        if (explicit != null && !explicit.isBlank()) {
            return explicit;
        }
        String env = System.getenv(ENV_VAR);
        return env == null || env.isBlank() ? null : env;
    }
}
