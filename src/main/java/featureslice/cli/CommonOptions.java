package featureslice.cli;

import featureslice.hotcrp.HotcrpCheckout;
import featureslice.hotcrp.HotcrpTarget;
import featureslice.validation.PhpRuntime;
import picocli.CommandLine.Option;

import java.nio.file.Path;

/** Options shared by commands that touch the HotCRP checkout or PHP. */
final class CommonOptions {
    @Option(names = "--checkout", paramLabel = "DIR",
            description = "Original HotCRP checkout (default: upstream/hotcrp).")
    Path checkout;

    @Option(names = "--php", paramLabel = "PHP",
            description = "PHP executable (default: $" + PhpRuntime.ENV_VAR + " or php on PATH).")
    String php;

    HotcrpCheckout hotcrpCheckout() {
        return new HotcrpCheckout(checkout != null ? checkout : Path.of(HotcrpTarget.descriptor().defaultCheckout()));
    }

    PhpRuntime phpRuntime() {
        return PhpRuntime.locate(php);
    }
}
