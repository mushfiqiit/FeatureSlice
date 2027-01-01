package featureslice.indexing;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import featureslice.cli.FeatureSliceCli;
import featureslice.hotcrp.HotcrpCheckout;
import featureslice.hotcrp.HotcrpLayout;
import featureslice.hotcrp.HotcrpTarget;
import featureslice.indexing.glean.GleanCliClient;
import featureslice.indexing.glean.GleanClient;
import featureslice.indexing.glean.GleanLaunchers;
import featureslice.indexing.glean.GleanSchema;
import featureslice.indexing.php.NikicPhpAstParser;
import featureslice.indexing.php.PhpParserTool;
import featureslice.model.Json;
import featureslice.model.TargetDescriptor;
import featureslice.retrieval.GitGrepTextSearchService;
import featureslice.retrieval.GitSourceCodeReader;
import featureslice.retrieval.StructuredRetrieval;
import featureslice.validation.PhpRuntime;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Indexes the pinned HotCRP checkout end to end. Fact generation always runs; ingestion into
 * Glean and the Angle verification checks run only when a Glean launcher is configured through
 * {@code -Dfeatureslice.glean=...} or {@code $FEATURESLICE_GLEAN} (e.g.
 * {@code docker-amd64:dgellow/glean@sha256:...}), and are skipped otherwise.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class HotcrpIndexIT {
    static TargetDescriptor target;
    static HotcrpCheckout checkout;
    static PhpRuntime php;
    static Path work;
    static IndexRequest request;
    static GleanPhpRepositoryIndexer.PreparedIndex prepared;

    @BeforeAll
    static void setUp() throws Exception {
        target = HotcrpTarget.descriptor();
        checkout = new HotcrpCheckout(Path.of(System.getProperty("featureslice.hotcrp.checkout", target.defaultCheckout())));
        php = PhpRuntime.locate(null);
        work = Path.of("target", "it-index").toAbsolutePath();
        PhpParserTool tool = new PhpParserTool(PhpParserTool.DEFAULT_DIR);
        tool.ensure();
        GleanPhpRepositoryIndexer indexer = new GleanPhpRepositoryIndexer(null, new NikicPhpAstParser(php, tool), php,
                new HotcrpLayout(), FeatureSliceCli.version());
        request = new IndexRequest(target.name(), target.repository(), checkout.root(), target.commit(),
                work.resolve(target.commit()), true);
        prepared = indexer.prepare(request);
    }

    @Test
    @Order(1)
    void everyPhpFileParsesAndAllFactKindsArePresent() {
        assertEquals(0, prepared.parseErrorFiles());
        assertTrue(prepared.phpFilesParsed() > 600, "php files: " + prepared.phpFilesParsed());
        Map<String, Long> c = prepared.factCounts();
        for (String p : List.of("IndexInfo", "File", "FileInfo", "Declaration", "FileDeclaration", "Member",
                "Reference", "ReferenceTarget", "Call", "Instantiation", "Inheritance", "InheritanceTarget", "Include")) {
            assertTrue(c.getOrDefault("fsphp." + p + ".1", 0L) > 0, p + " missing: " + c);
        }
        Map<String, Long> r = prepared.resolutionCounts();
        for (String res : List.of("RESOLVED", "AMBIGUOUS", "UNRESOLVED", "BUILTIN", "DYNAMIC")) {
            assertTrue(r.getOrDefault("ALL." + res, 0L) > 0, res + ": " + r);
        }
    }

    @Test
    @Order(2)
    void csvDeclarationsAndIncludesMatchTheSource() throws Exception {
        GitSourceCodeReader src = new GitSourceCodeReader(checkout.root(), target.commit());
        Map<String, JsonNode> decls = new HashMap<>();
        Map<Long, String> files = new HashMap<>();
        List<JsonNode> includes = new java.util.ArrayList<>();
        try (JsonParser jp = Json.mapper().getFactory().createParser(prepared.factFile().toFile())) {
            jp.nextToken(); // [
            while (jp.nextToken() == JsonToken.START_OBJECT) {
                JsonNode group = Json.mapper().readTree(jp);
                String pred = group.path("predicate").asText();
                for (JsonNode f : group.path("facts")) {
                    switch (pred) {
                        case "fsphp.File.1" -> files.put(f.path("id").asLong(), f.path("key").asText());
                        case "fsphp.Declaration.1" -> {
                            String q = f.path("key").path("qname").asText();
                            if (q.startsWith("CsvParser")) {
                                decls.put(q, f.path("key"));
                            }
                        }
                        case "fsphp.Include.1" -> includes.add(f.path("key"));
                        default -> { }
                    }
                }
            }
        }
        JsonNode cls = decls.get("CsvParser");
        assertEquals("lib/csv.php", files.get(cls.path("location").path("file").asLong()));
        assertTrue(src.line("lib/csv.php", cls.path("location").path("startLine").asInt()).contains("class CsvParser"));
        JsonNode m = decls.get("CsvParser::next_row");
        assertTrue(src.line("lib/csv.php", m.path("location").path("startLine").asInt()).contains("function next_row"));

        long initIncludes = includes.stream()
                .filter(i -> "src/init.php".equals(files.get(i.path("file").asLong()))).count();
        long sourceRequires = src.read("src/init.php").lines()
                .filter(l -> l.trim().matches("(require|include)(_once)?\\b.*")).count();
        assertEquals(sourceRequires, initIncludes);
    }

    @Test
    @Order(3)
    void gleanIngestionAndAngleVerification() throws Exception {
        String spec = System.getProperty("featureslice.glean", System.getenv(GleanLaunchers.ENV_VAR));
        assumeTrue(spec != null && !spec.isBlank(), "no Glean launcher configured; skipping Glean ingestion");
        Path gleanWork = work.resolve("glean");
        GleanClient glean = new GleanCliClient(GleanLaunchers.parse(spec), gleanWork.resolve("db"),
                GleanSchema.writeTo(gleanWork.resolve("schema")), gleanWork.resolve("work"));
        GleanPhpRepositoryIndexer indexer = new GleanPhpRepositoryIndexer(glean, null, php, new HotcrpLayout(),
                FeatureSliceCli.version());
        IndexResult result = indexer.ingest(request, prepared);
        assertTrue(glean.exists(result.db()));
        IndexVerifier v = new IndexVerifier(new StructuredRetrieval(glean, result.db()),
                new GitSourceCodeReader(checkout.root(), target.commit()),
                new GitGrepTextSearchService(checkout.root(), target.commit(), new HotcrpLayout()),
                php, checkout.root(), target.repository(), gleanWork.resolve("verify"));
        List<IndexVerifier.Check> checks = v.verifyHotcrp();
        for (IndexVerifier.Check c : checks) {
            assertTrue(c.passed(), c.name() + ": " + c.details());
        }
        assertTrue(Files.exists(result.outputDir().resolve("provenance.json")));
    }
}
