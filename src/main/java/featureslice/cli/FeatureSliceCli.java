package featureslice.cli;

import picocli.CommandLine;
import picocli.CommandLine.Command;

/** Entry point of the executable JAR. */
@Command(name = "featureslice",
        mixinStandardHelpOptions = true,
        versionProvider = FeatureSliceCli.Version.class,
        description = "Extract independently executable feature subsystems from existing repositories.",
        subcommands = {EnvCommand.class, HotcrpCommand.class, IndexCommand.class, CommandLine.HelpCommand.class})
public final class FeatureSliceCli implements Runnable {
    public static final int EXIT_OK = 0;
    public static final int EXIT_FAILED = 1;

    @CommandLine.Spec
    CommandLine.Model.CommandSpec spec;

    @Override
    public void run() {
        spec.commandLine().usage(spec.commandLine().getOut());
    }

    public static CommandLine commandLine() {
        return new CommandLine(new FeatureSliceCli()).setCaseInsensitiveEnumValuesAllowed(true);
    }

    public static void main(String[] args) {
        System.exit(commandLine().execute(args));
    }

    /** Version string: {@code Implementation-Version} of the JAR, or {@code dev} when run from classes. */
    public static String version() {
        String v = FeatureSliceCli.class.getPackage().getImplementationVersion();
        return v != null ? v : "dev";
    }

    static final class Version implements CommandLine.IVersionProvider {
        @Override
        public String[] getVersion() {
            return new String[] {"FeatureSlice " + version(), "Java " + System.getProperty("java.version")};
        }
    }
}
