package featureslice.validation;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** A PHP command-line interpreter used to execute original and extracted PHP code. */
public final class PhpRuntime {
    /** Environment variable that overrides the php executable. */
    public static final String ENV_VAR = "FEATURESLICE_PHP";

    private final String executable;

    public PhpRuntime(String executable) {
        this.executable = executable;
    }

    /** {@code explicit} if given, else {@code $FEATURESLICE_PHP}, else {@code php} on the PATH. */
    public static PhpRuntime locate(String explicit) {
        if (explicit != null && !explicit.isBlank()) {
            return new PhpRuntime(explicit);
        }
        String env = System.getenv(ENV_VAR);
        return new PhpRuntime(env != null && !env.isBlank() ? env : "php");
    }

    public String executable() {
        return executable;
    }

    /** Runs {@code php args...}. */
    public ProcessResult run(List<String> args, Path workingDir) throws IOException {
        return run(args, workingDir, Map.of());
    }

    /** Runs {@code php args...} with extra environment variables. */
    public ProcessResult run(List<String> args, Path workingDir, Map<String, String> env) throws IOException {
        List<String> cmd = new ArrayList<>();
        cmd.add(executable);
        cmd.addAll(args);
        return ProcessRunner.run(cmd, workingDir, env, ProcessRunner.DEFAULT_TIMEOUT);
    }

    public String version() throws IOException {
        return evalOrThrow("echo PHP_VERSION;").trim();
    }

    public Set<String> extensions() throws IOException {
        ProcessResult r = run(List.of("-m"), null);
        if (!r.succeeded()) {
            throw new IOException("php -m failed: " + r.stderr());
        }
        Set<String> exts = new TreeSet<>();
        for (String line : r.stdout().split("\\R")) {
            String s = line.trim();
            if (!s.isEmpty() && !s.startsWith("[")) {
                exts.add(s.toLowerCase(Locale.ROOT));
            }
        }
        return exts;
    }

    public String loadedIniFile() throws IOException {
        String s = evalOrThrow("echo (string) php_ini_loaded_file();").trim();
        return s.isEmpty() ? null : s;
    }

    private String evalOrThrow(String code) throws IOException {
        ProcessResult r = run(List.of("-r", code), null);
        if (!r.succeeded()) {
            throw new IOException("php -r failed (exit " + r.exitCode() + "): " + r.stderr());
        }
        return r.stdout();
    }

    /** Checks this interpreter against a target's PHP requirements. */
    public PhpEnvironmentReport check(String minVersion, Collection<String> testedMinorVersions,
                                      Collection<String> requiredExtensions) {
        try {
            String version = version();
            VersionNumber v = VersionNumber.parse(version);
            Set<String> loaded = extensions();
            List<String> missing = requiredExtensions.stream()
                    .filter(e -> !loaded.contains(e.toLowerCase(Locale.ROOT)))
                    .toList();
            return new PhpEnvironmentReport(executable, version, minVersion,
                    v.compareTo(VersionNumber.parse(minVersion)) >= 0,
                    testedMinorVersions.contains(v.minor()),
                    loadedIniFile(), missing, null);
        } catch (IOException | IllegalArgumentException e) {
            return new PhpEnvironmentReport(executable, null, minVersion, false, false, null,
                    List.copyOf(requiredExtensions), e.getMessage());
        }
    }
}
