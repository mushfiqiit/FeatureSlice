package featureslice.cli;

import featureslice.hotcrp.HotcrpTarget;
import featureslice.model.Json;
import featureslice.model.TargetDescriptor;
import featureslice.validation.PhpEnvironmentReport;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;

import java.io.PrintWriter;
import java.util.concurrent.Callable;

@Command(name = "env", mixinStandardHelpOptions = true,
        description = "Check the PHP execution environment against HotCRP's requirements.")
final class EnvCommand implements Callable<Integer> {
    @Mixin
    CommonOptions common;

    @Option(names = "--json", description = "Print the report as JSON.")
    boolean json;

    @picocli.CommandLine.Spec
    picocli.CommandLine.Model.CommandSpec spec;

    @Override
    public Integer call() throws Exception {
        TargetDescriptor t = HotcrpTarget.descriptor();
        PhpEnvironmentReport r = common.phpRuntime()
                .check(t.minPhpVersion(), t.testedPhpVersions(), t.requiredPhpExtensions());
        PrintWriter out = spec.commandLine().getOut();
        if (json) {
            out.println(Json.mapper().writeValueAsString(r));
        } else {
            out.printf("php executable:     %s%n", r.executable());
            if (r.error() != null) {
                out.printf("error:              %s%n", r.error());
            } else {
                out.printf("php version:        %s (requires >= %s) %s%n", r.version(), r.minVersion(),
                        r.versionSupported() ? "OK" : "TOO OLD");
                out.printf("tested by HotCRP:   %s%s%n", r.testedByTarget() ? "yes" : "no",
                        r.testedByTarget() ? "" : " (HotCRP CI covers " + t.testedPhpVersions() + ")");
                out.printf("php.ini:            %s%n", r.loadedIniFile());
                out.printf("extensions:         %s%n", r.missingExtensions().isEmpty()
                        ? "all required present " + t.requiredPhpExtensions()
                        : "MISSING " + r.missingExtensions());
            }
            out.printf("status:             %s%n", r.ok() ? "OK" : "FAILED");
        }
        out.flush();
        return r.ok() ? FeatureSliceCli.EXIT_OK : FeatureSliceCli.EXIT_FAILED;
    }
}
