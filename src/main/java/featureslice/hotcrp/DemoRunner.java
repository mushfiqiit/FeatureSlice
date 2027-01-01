package featureslice.hotcrp;

import com.fasterxml.jackson.databind.JsonNode;
import featureslice.model.ArtifactKind;
import featureslice.model.ArtifactRecord;
import featureslice.model.CheckoutStatus;
import featureslice.model.Json;
import featureslice.model.ProvenanceManifest;
import featureslice.model.SourceFileRecord;
import featureslice.model.TargetDescriptor;
import featureslice.validation.PhpRuntime;
import featureslice.validation.ProcessResult;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * Runs a bundled demo feature against the unmodified original checkout and records a baseline.
 *
 * <p>The run directory receives the driver scripts and case inputs (copied from FeatureSlice's
 * resources), each case's recorded stdout, HotCRP's own unit-test summary, and a
 * {@code provenance.json}. Expected outputs are never written by hand: every recorded output
 * comes from executing the original code.
 */
public final class DemoRunner {
    static final String UPSTREAM_TEST_HARNESS = "harness/run_upstream_unit_tests.php";

    private final TargetDescriptor target;
    private final HotcrpCheckout checkout;
    private final PhpRuntime php;
    private final String featuresliceVersion;

    public DemoRunner(TargetDescriptor target, HotcrpCheckout checkout, PhpRuntime php, String featuresliceVersion) {
        this.target = target;
        this.checkout = checkout;
        this.php = php;
        this.featuresliceVersion = featuresliceVersion;
    }

    public DemoRunResult run(DemoDescriptor demo, Path runDirArg) throws IOException {
        // PHP runs with the run directory as its working directory, so every path handed to it
        // must be absolute.
        Path runDir = runDirArg.toAbsolutePath().normalize();
        CheckoutStatus before = checkout.verify(target.commit());
        if (!before.ok()) {
            throw new IOException("Original checkout failed verification; refusing to record a baseline: " + before);
        }
        Files.createDirectories(runDir);
        String phpVersion = php.version();
        ProvenanceManifest prov = new ProvenanceManifest(
                "Baseline of HotCRP demo '" + demo.name() + "' executed on the original checkout", featuresliceVersion)
                .putEnvironment("php.executable", php.executable())
                .putEnvironment("php.version", phpVersion)
                .putEnvironment("target.repository", target.repository())
                .putEnvironment("target.commit", target.commit())
                .putEnvironment("target.checkout", checkout.root().toString());

        // 1. Materialize FeatureSlice-authored drivers and inputs.
        String demoRes = "demos/" + demo.name() + "/";
        Path harness = copyResource(UPSTREAM_TEST_HARNESS, runDir.resolve("driver/run_upstream_unit_tests.php"), prov, runDir);
        Path driver = copyResource(demoRes + demo.driver(), runDir.resolve("driver/" + demo.driver()), prov, runDir);

        // 2. HotCRP's own unit tests for the feature.
        ProcessResult ut = php.run(List.of(harness.toString(), checkout.root().toString(), demo.upstreamTestGlob()), runDir);
        Path utOut = runDir.resolve("upstream-tests.json");
        Files.writeString(utOut, ut.stdout(), StandardCharsets.UTF_8);
        JsonNode utJson = parseOrNull(ut.stdout());
        boolean utOk = ut.succeeded() && utJson != null && utJson.path("ok").asBoolean(false)
                && ut.stderr().isBlank();
        prov.addArtifact(recorded(runDir, utOut, "php driver/run_upstream_unit_tests.php <checkout> " + demo.upstreamTestGlob(),
                List.of("driver/run_upstream_unit_tests.php", "test/t_unit.php@" + target.commit()), ut));

        // 3. Each input case through the driver.
        List<DemoRunResult.CaseResult> cases = new ArrayList<>();
        TreeSet<String> loaded = new TreeSet<>();
        for (String name : demo.cases()) {
            Path in = copyResource(demoRes + "cases/" + name + ".json", runDir.resolve("cases/" + name + ".json"), prov, runDir);
            Path includes = runDir.resolve("trace/" + name + ".includes.json");
            Files.createDirectories(includes.getParent());
            ProcessResult r = php.run(List.of(driver.toString(), checkout.root().toString(), in.toString()), runDir,
                    Map.of("FEATURESLICE_INCLUDES_OUT", includes.toString()));
            Path out = runDir.resolve("outputs/" + name + ".json");
            Files.createDirectories(out.getParent());
            Files.writeString(out, r.stdout(), StandardCharsets.UTF_8);
            if (!r.stderr().isBlank()) {
                Files.writeString(runDir.resolve("outputs/" + name + ".stderr"), r.stderr(), StandardCharsets.UTF_8);
            }
            prov.addArtifact(recorded(runDir, out, "php driver/" + demo.driver() + " <checkout> cases/" + name + ".json",
                    List.of("driver/" + demo.driver(), "cases/" + name + ".json"), r));
            loaded.addAll(checkoutRelative(includes));
            cases.add(new DemoRunResult.CaseResult(name, r.exitCode(), parseOrNull(r.stdout()) != null,
                    r.stderr(), runDir.relativize(out).toString()));
        }

        // 4. Identify the original files that executed.
        for (String rel : loaded) {
            prov.addOriginalSource(new SourceFileRecord(target.repository(), target.commit(), rel,
                    ProvenanceManifest.sha256(checkout.root().resolve(rel))));
        }

        CheckoutStatus after = checkout.verify(target.commit());
        DemoRunResult result = new DemoRunResult(demo.name(), runDir, phpVersion, before, after, utJson, utOk,
                cases, List.copyOf(loaded));
        Path summary = runDir.resolve("summary.json");
        Json.mapper().writeValue(summary.toFile(), summaryOf(result));
        prov.addArtifact(new ArtifactRecord("summary.json", ArtifactKind.GENERATED, ProvenanceManifest.sha256(summary),
                null, "featureslice hotcrp demo", List.of(), Map.of()));
        prov.writeTo(runDir);
        return result;
    }

    private static Map<String, Object> summaryOf(DemoRunResult r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("demo", r.demo());
        m.put("ok", r.ok());
        m.put("phpVersion", r.phpVersion());
        m.put("checkoutHead", r.before().head());
        m.put("checkoutPristineBefore", r.before().pristine());
        m.put("checkoutPristineAfter", r.after().pristine());
        m.put("upstreamTestsOk", r.upstreamTestsOk());
        if (r.upstreamTests() != null) {
            m.put("upstreamTestMethods", r.upstreamTests().path("methods").size());
            m.put("upstreamAssertions", r.upstreamTests().path("assertions").asInt());
            m.put("upstreamSuccesses", r.upstreamTests().path("successes").asInt());
        }
        m.put("cases", r.cases());
        m.put("loadedOriginalFiles", r.loadedFiles());
        return m;
    }

    private List<String> checkoutRelative(Path includesJson) throws IOException {
        List<String> rel = new ArrayList<>();
        if (!Files.exists(includesJson)) {
            return rel;
        }
        Path root = checkout.root().toRealPath();
        for (JsonNode n : Json.mapper().readTree(includesJson.toFile())) {
            Path p = Path.of(n.asText()).toRealPath();
            if (p.startsWith(root)) {
                rel.add(root.relativize(p).toString());
            }
        }
        return rel;
    }

    private static Path copyResource(String resource, Path dest, ProvenanceManifest prov, Path runDir) throws IOException {
        Files.createDirectories(dest.getParent());
        try (InputStream in = HotcrpTarget.open(resource)) {
            Files.write(dest, in.readAllBytes());
        }
        prov.addArtifact(new ArtifactRecord(runDir.relativize(dest).toString(), ArtifactKind.FEATURESLICE_RESOURCE,
                ProvenanceManifest.sha256(dest), "classpath:" + HotcrpTarget.RESOURCE_ROOT + resource,
                null, List.of(), Map.of()));
        return dest;
    }

    private ArtifactRecord recorded(Path runDir, Path out, String generator, List<String> inputs, ProcessResult r)
            throws IOException {
        return new ArtifactRecord(runDir.relativize(out).toString(), ArtifactKind.RECORDED_OUTPUT,
                ProvenanceManifest.sha256(out), target.repository() + "@" + target.commit(), generator, inputs,
                Map.of("exitCode", Integer.toString(r.exitCode()),
                        "stderrBytes", Integer.toString(r.stderr().length()),
                        "elapsedMillis", Long.toString(r.elapsed().toMillis())));
    }

    private static JsonNode parseOrNull(String s) {
        try {
            return s.isBlank() ? null : Json.mapper().readTree(s);
        } catch (IOException e) {
            return null;
        }
    }
}
