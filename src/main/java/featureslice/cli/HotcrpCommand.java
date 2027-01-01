package featureslice.cli;

import featureslice.hotcrp.DemoRunResult;
import featureslice.hotcrp.DemoRunner;
import featureslice.hotcrp.HotcrpCheckout;
import featureslice.hotcrp.HotcrpTarget;
import featureslice.indexing.HotcrpInventoryScanner;
import featureslice.indexing.RepositoryInventory;
import featureslice.model.CheckoutStatus;
import featureslice.model.Json;
import featureslice.model.TargetDescriptor;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

import java.io.PrintWriter;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.Callable;

@Command(name = "hotcrp", mixinStandardHelpOptions = true,
        description = "Work with the pinned original HotCRP checkout.",
        subcommands = {HotcrpCommand.Fetch.class, HotcrpCommand.Verify.class,
                HotcrpCommand.Inspect.class, HotcrpCommand.Demo.class})
final class HotcrpCommand implements Runnable {
    @CommandLine.Spec
    CommandLine.Model.CommandSpec spec;

    @Override
    public void run() {
        spec.commandLine().usage(spec.commandLine().getOut());
    }

    @Command(name = "fetch", mixinStandardHelpOptions = true,
            description = "Clone HotCRP at the pinned commit, or confirm an existing checkout is at it.")
    static final class Fetch implements Callable<Integer> {
        @Mixin CommonOptions common;
        @CommandLine.Spec CommandLine.Model.CommandSpec spec;

        @Option(names = "--source", paramLabel = "URL|DIR",
                description = "Clone/fetch source (default: the canonical repository). A local clone works.")
        String source;

        @Option(names = "--sync", description = "Move an existing pristine checkout to the pinned commit.")
        boolean sync;

        @Override
        public Integer call() throws Exception {
            TargetDescriptor t = HotcrpTarget.descriptor();
            HotcrpCheckout co = common.hotcrpCheckout();
            HotcrpCheckout.FetchOutcome outcome = co.fetch(source != null ? source : t.repository(), t.commit(), sync);
            PrintWriter out = spec.commandLine().getOut();
            out.printf("%s: %s at %s%n", outcome, co.root(), t.commit());
            out.flush();
            return FeatureSliceCli.EXIT_OK;
        }
    }

    @Command(name = "verify", mixinStandardHelpOptions = true,
            description = "Verify the checkout exists, is at the pinned commit, and is unmodified.")
    static final class Verify implements Callable<Integer> {
        @Mixin CommonOptions common;
        @CommandLine.Spec CommandLine.Model.CommandSpec spec;

        @Option(names = "--json", description = "Print the status as JSON.")
        boolean json;

        @Override
        public Integer call() throws Exception {
            TargetDescriptor t = HotcrpTarget.descriptor();
            CheckoutStatus st = common.hotcrpCheckout().verify(t.commit());
            PrintWriter out = spec.commandLine().getOut();
            if (json) {
                out.println(Json.mapper().writeValueAsString(st));
            } else {
                out.printf("checkout:      %s%n", st.path());
                out.printf("exists:        %s%n", st.exists());
                out.printf("pinned commit: %s%n", t.commit());
                out.printf("HEAD:          %s %s%n", st.head(), st.commitMatches() ? "(matches)" : "(MISMATCH)");
                out.printf("pristine:      %s%n", st.pristine() ? "yes" : "NO " + st.dirtyEntries());
                out.printf("status:        %s%n", st.ok() ? "OK" : "FAILED");
            }
            out.flush();
            return st.ok() ? FeatureSliceCli.EXIT_OK : FeatureSliceCli.EXIT_FAILED;
        }
    }

    @Command(name = "inspect", mixinStandardHelpOptions = true,
            description = "Print a static inventory of the checkout (autoloader, bootstrap, components, tests).")
    static final class Inspect implements Callable<Integer> {
        @Mixin CommonOptions common;
        @CommandLine.Spec CommandLine.Model.CommandSpec spec;

        @Override
        public Integer call() throws Exception {
            RepositoryInventory inv = HotcrpInventoryScanner.scan(common.hotcrpCheckout().root());
            PrintWriter out = spec.commandLine().getOut();
            out.println(Json.mapper().writeValueAsString(inv));
            out.flush();
            return FeatureSliceCli.EXIT_OK;
        }
    }

    @Command(name = "demo", mixinStandardHelpOptions = true,
            description = "Run a bundled demo feature on the original checkout and record a baseline with provenance.")
    static final class Demo implements Callable<Integer> {
        @Mixin CommonOptions common;
        @CommandLine.Spec CommandLine.Model.CommandSpec spec;

        @Parameters(index = "0", defaultValue = "csv_parser", paramLabel = "DEMO",
                description = "Demo name (default: ${DEFAULT-VALUE}).")
        String demo;

        @Option(names = "--workspace", paramLabel = "DIR", defaultValue = "workspace",
                description = "Where generated artifacts go (default: ${DEFAULT-VALUE}).")
        Path workspace;

        @Override
        public Integer call() throws Exception {
            TargetDescriptor t = HotcrpTarget.descriptor();
            String stamp = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC).format(Instant.now());
            Path runDir = workspace.resolve("baselines/hotcrp").resolve(demo).resolve(stamp);
            DemoRunResult r = new DemoRunner(t, common.hotcrpCheckout(), common.phpRuntime(), FeatureSliceCli.version())
                    .run(HotcrpTarget.demo(demo), runDir);
            PrintWriter out = spec.commandLine().getOut();
            out.printf("demo:              %s (PHP %s, HotCRP %s)%n", r.demo(), r.phpVersion(), r.before().head());
            out.printf("upstream tests:    %s (%d methods, %d/%d assertions)%n", r.upstreamTestsOk() ? "PASS" : "FAIL",
                    r.upstreamTests() == null ? 0 : r.upstreamTests().path("methods").size(),
                    r.upstreamTests() == null ? 0 : r.upstreamTests().path("successes").asInt(),
                    r.upstreamTests() == null ? 0 : r.upstreamTests().path("assertions").asInt());
            for (DemoRunResult.CaseResult c : r.cases()) {
                out.printf("case %-22s %s%n", c.name(), c.ok() ? "OK" : "FAIL (exit " + c.exitCode() + ") " + c.stderr().trim());
            }
            out.printf("original files run: %d %s%n", r.loadedFiles().size(), r.loadedFiles());
            out.printf("checkout pristine: before=%s after=%s%n", r.before().pristine(), r.after().pristine());
            out.printf("baseline:          %s%n", r.runDir());
            out.printf("status:            %s%n", r.ok() ? "OK" : "FAILED");
            out.flush();
            return r.ok() ? FeatureSliceCli.EXIT_OK : FeatureSliceCli.EXIT_FAILED;
        }
    }
}
