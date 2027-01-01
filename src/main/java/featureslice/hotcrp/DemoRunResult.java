package featureslice.hotcrp;

import com.fasterxml.jackson.databind.JsonNode;
import featureslice.model.CheckoutStatus;

import java.nio.file.Path;
import java.util.List;

/**
 * Result of running a demo feature against the original checkout.
 *
 * @param demo              demo name
 * @param runDir            directory holding outputs and {@code provenance.json}
 * @param phpVersion        PHP version used
 * @param before            checkout status before the run
 * @param after             checkout status after the run
 * @param upstreamTests     JSON summary from HotCRP's own unit tests for the feature
 * @param upstreamTestsOk   whether every selected upstream test passed
 * @param cases             per-case results
 * @param loadedFiles       original files loaded while running the cases (relative to the checkout)
 */
public record DemoRunResult(String demo, Path runDir, String phpVersion, CheckoutStatus before,
                            CheckoutStatus after, JsonNode upstreamTests, boolean upstreamTestsOk,
                            List<CaseResult> cases, List<String> loadedFiles) {

    public DemoRunResult {
        cases = List.copyOf(cases);
        loadedFiles = List.copyOf(loadedFiles);
    }

    /**
     * @param name     case name
     * @param exitCode driver exit status
     * @param validJson whether stdout parsed as JSON
     * @param stderr   driver stderr (warnings, deprecations)
     * @param output   path of the recorded stdout, relative to the run directory
     */
    public record CaseResult(String name, int exitCode, boolean validJson, String stderr, String output) {
        public boolean ok() {
            return exitCode == 0 && validJson && stderr.isBlank();
        }
    }

    public boolean ok() {
        return before.ok() && after.ok() && upstreamTestsOk && !cases.isEmpty()
                && cases.stream().allMatch(CaseResult::ok);
    }
}
