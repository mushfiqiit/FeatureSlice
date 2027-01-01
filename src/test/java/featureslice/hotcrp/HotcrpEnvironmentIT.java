package featureslice.hotcrp;

import com.fasterxml.jackson.databind.JsonNode;
import featureslice.cli.FeatureSliceCli;
import featureslice.indexing.HotcrpInventoryScanner;
import featureslice.indexing.RepositoryInventory;
import featureslice.model.ArtifactKind;
import featureslice.model.CheckoutStatus;
import featureslice.model.Json;
import featureslice.model.ProvenanceManifest;
import featureslice.model.TargetDescriptor;
import featureslice.validation.PhpEnvironmentReport;
import featureslice.validation.PhpRuntime;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the real environment: PHP, the pinned original HotCRP checkout, and the CSV demo feature
 * executed on the original. Runs in {@code mvn verify}; skip with {@code -DskipITs}.
 *
 * <p>Checkout location: system property {@code featureslice.hotcrp.checkout} (set by the POM to
 * {@code upstream/hotcrp}). PHP: {@code $FEATURESLICE_PHP} or {@code php} on the PATH.
 */
class HotcrpEnvironmentIT {
    static TargetDescriptor target;
    static HotcrpCheckout checkout;
    static PhpRuntime php;

    @BeforeAll
    static void setUp() {
        target = HotcrpTarget.descriptor();
        checkout = new HotcrpCheckout(Path.of(System.getProperty("featureslice.hotcrp.checkout", target.defaultCheckout())));
        php = PhpRuntime.locate(null);
    }

    @Test
    void phpSatisfiesHotcrpRequirements() {
        PhpEnvironmentReport r = php.check(target.minPhpVersion(), target.testedPhpVersions(), target.requiredPhpExtensions());
        assertTrue(r.ok(), r.toString());
    }

    @Test
    void checkoutIsPinnedAndPristine() throws Exception {
        CheckoutStatus st = checkout.verify(target.commit());
        assertTrue(st.exists(), "Missing checkout; run: java -jar target/featureslice-*.jar hotcrp fetch");
        assertEquals(target.commit(), st.head());
        assertTrue(st.pristine(), st.dirtyEntries().toString());
    }

    @Test
    void inventoryReflectsHotcrpStructure() throws Exception {
        RepositoryInventory inv = HotcrpInventoryScanner.scan(checkout.root());
        assertEquals("lib/csv.php", inv.autoloadClassMap().get("CsvParser"));
        assertEquals(java.util.List.of("p_", "src/pages"), inv.autoloadSuffixMap().get("_page.php"));
        assertEquals("src/siteloader.php", inv.bootstrapIncludes().get(0));
        assertTrue(inv.bootstrapIncludes().contains("lib/base.php"));
        assertTrue(inv.componentFiles().contains("pages.json"));
        assertTrue(inv.testClasses().contains("t_unit.php"));
        assertTrue(inv.schemaTables() > 0);
    }

    @Test
    void demoCommandWorksWithRelativeWorkspace() throws Exception {
        // Relative to the Maven working directory (the project root), inside target/.
        Path rel = Path.of("target/it-workspace");
        java.io.StringWriter out = new java.io.StringWriter();
        picocli.CommandLine cl = FeatureSliceCli.commandLine();
        cl.setOut(new java.io.PrintWriter(out));
        int code = cl.execute("hotcrp", "demo", "csv_parser", "--workspace", rel.toString(),
                "--checkout", checkout.root().toString());
        assertEquals(0, code, out.toString());
        assertTrue(out.toString().contains("status:            OK"), out.toString());
    }

    @Test
    void csvDemoRunsOnOriginalAndLeavesCheckoutUntouched(@TempDir Path ws) throws Exception {
        DemoDescriptor demo = HotcrpTarget.demo("csv_parser");
        DemoRunner runner = new DemoRunner(target, checkout, php, FeatureSliceCli.version());
        DemoRunResult a = runner.run(demo, ws.resolve("a"));
        DemoRunResult b = runner.run(demo, ws.resolve("b"));

        assertTrue(a.upstreamTestsOk(), String.valueOf(a.upstreamTests()));
        assertTrue(a.upstreamTests().path("methods").size() > 0);
        assertEquals(a.upstreamTests().path("assertions").asInt(), a.upstreamTests().path("successes").asInt());
        for (DemoRunResult.CaseResult c : a.cases()) {
            assertTrue(c.ok(), c.toString());
        }
        assertTrue(a.after().ok(), "Checkout changed during the run: " + a.after());
        assertTrue(a.ok());

        // The feature's file is among the original files actually executed.
        assertTrue(a.loadedFiles().contains(demo.primaryFile()), a.loadedFiles().toString());
        assertTrue(a.loadedFiles().contains("lib/base.php"));

        // Deterministic: a second run records byte-identical outputs.
        for (DemoRunResult.CaseResult c : a.cases()) {
            assertEquals(Files.readString(ws.resolve("a").resolve(c.output())),
                    Files.readString(ws.resolve("b").resolve(c.output())), c.name());
        }

        // Provenance: every file in the bundle is recorded, with the correct hash.
        ProvenanceManifest prov = ProvenanceManifest.read(ws.resolve("a").resolve(ProvenanceManifest.FILE_NAME));
        assertEquals(target.commit(), prov.getEnvironment().get("target.commit"));
        assertNotNull(prov.getEnvironment().get("php.version"));
        assertFalse(prov.getOriginalSources().isEmpty());
        for (var art : prov.getArtifacts()) {
            assertEquals(ProvenanceManifest.sha256(ws.resolve("a").resolve(art.path())), art.sha256(), art.path());
        }
        assertEquals(demo.cases().size(), prov.getArtifacts().stream()
                .filter(x -> x.kind() == ArtifactKind.RECORDED_OUTPUT && x.path().startsWith("outputs/")).count());

        // Sanity: recorded output is the parser's behavior, e.g. the header row of a header case.
        JsonNode hdr = Json.mapper().readTree(ws.resolve("a/outputs/header_map.json").toFile());
        assertEquals("paper", hdr.path("header").path(0).asText());
    }
}
