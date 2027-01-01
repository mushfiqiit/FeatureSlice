package featureslice.indexing.glean;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Runs a locally installed {@code glean} binary. */
public final class NativeGleanLauncher implements GleanLauncher {
    private final String executable;

    public NativeGleanLauncher(String executable) {
        this.executable = executable;
    }

    @Override
    public List<String> command(List<String> gleanArgs, List<Path> mounts) {
        List<String> cmd = new ArrayList<>();
        cmd.add(executable);
        cmd.addAll(gleanArgs);
        return cmd;
    }

    @Override
    public String path(Path hostPath) {
        return hostPath.toAbsolutePath().normalize().toString();
    }

    @Override
    public String description() {
        return "native:" + executable;
    }
}
