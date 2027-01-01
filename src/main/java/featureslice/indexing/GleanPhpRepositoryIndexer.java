package featureslice.indexing;

import featureslice.indexing.glean.GleanClient;
import featureslice.indexing.glean.GleanDb;
import featureslice.indexing.glean.GleanFactWriter;
import featureslice.indexing.glean.GleanSchema;
import featureslice.indexing.php.FileAst;
import featureslice.indexing.php.FileFacts;
import featureslice.indexing.php.PhpAstParser;
import featureslice.indexing.php.PhpBuiltins;
import featureslice.indexing.php.PhpFactExtractor;
import featureslice.indexing.php.PhpReference;
import featureslice.indexing.php.PhpReferenceResolver;
import featureslice.model.ArtifactKind;
import featureslice.model.ArtifactRecord;
import featureslice.model.Json;
import featureslice.model.ProvenanceManifest;
import featureslice.validation.PhpRuntime;
import featureslice.validation.ProcessResult;
import featureslice.validation.ProcessRunner;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * {@link RepositoryIndexer} for PHP repositories, storing facts in Glean.
 *
 * <p>Pipeline, all orchestrated here in Java: list the files tracked at the commit
 * ({@code git ls-files}), parse PHP files ({@link PhpAstParser}), extract facts
 * ({@link PhpFactExtractor}), resolve references across files ({@link PhpReferenceResolver}),
 * write a Glean JSON batch ({@link GleanFactWriter}), and create and finish the Glean database
 * {@code <repository>/<commit>} ({@link GleanClient}). The bundle directory keeps the fact file,
 * the schema used, a summary and {@code provenance.json}.
 */
public final class GleanPhpRepositoryIndexer implements RepositoryIndexer {
    public static final String INDEXER = "featureslice-php-indexer/1";

    private final GleanClient glean;
    private final PhpAstParser parser;
    private final PhpRuntime php;
    private final RepositoryLayout layout;
    private final String featuresliceVersion;

    public GleanPhpRepositoryIndexer(GleanClient glean, PhpAstParser parser, PhpRuntime php, RepositoryLayout layout,
                                     String featuresliceVersion) {
        this.glean = glean;
        this.parser = parser;
        this.php = php;
        this.layout = layout;
        this.featuresliceVersion = featuresliceVersion;
    }

    /** Facts generated for one commit, ready to be written into Glean. */
    public record PreparedIndex(GleanDb db, Path outputDir, Path factFile, Path schemaDir, int filesIndexed,
                                int phpFilesParsed, int parseErrorFiles, Map<String, Long> factCounts,
                                Map<String, Long> resolutionCounts, String phpVersion) {}

    @Override
    public IndexResult index(IndexRequest req) throws IOException {
        PreparedIndex p = prepare(req);
        return ingest(req, p);
    }

    /** Parses, extracts, resolves and writes the Glean fact batch; does not touch Glean. */
    public PreparedIndex prepare(IndexRequest req) throws IOException {
        Path checkout = req.checkout().toAbsolutePath().normalize();
        String head = git(checkout, "rev-parse", "HEAD").trim();
        if (!head.equals(req.commit())) {
            throw new IOException("Checkout is at " + head + ", not " + req.commit());
        }
        Path out = req.outputDir().toAbsolutePath().normalize();
        Files.createDirectories(out);
        GleanDb db = new GleanDb(req.repositoryName(), req.commit());

        List<String> allFiles = java.util.Arrays.stream(git(checkout, "ls-files", "-z").split("\0"))
                .filter(f -> !f.isEmpty()).sorted().toList();
        List<String> phpFiles = allFiles.stream().filter(layout::isPhp).toList();

        PhpBuiltins builtins = PhpBuiltins.load(php, out.resolve("work"));
        PhpAstParser.ParseRun run = parser.parse(checkout, phpFiles, out.resolve("work"));
        PhpFactExtractor extractor = new PhpFactExtractor(layout, new HashSet<>(allFiles));
        List<FileFacts> facts = new ArrayList<>();
        int errorFiles = 0;
        for (int i = 0; i < run.size(); i++) {
            FileAst ast = run.read(i);
            if (!ast.errors().isEmpty()) {
                errorFiles++;
            }
            facts.add(extractor.extract(ast));
        }
        new PhpReferenceResolver(builtins).resolve(facts);

        Map<String, Long> resolutions = new TreeMap<>();
        for (FileFacts f : facts) {
            for (PhpReference r : f.references) {
                resolutions.merge(r.kind + "." + r.resolution, 1L, Long::sum);
                resolutions.merge("ALL." + r.resolution, 1L, Long::sum);
            }
        }

        String createdAt = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString();
        Path factFile = out.resolve("facts.json");
        Map<String, Long> counts = new GleanFactWriter().write(factFile,
                new GleanFactWriter.IndexInfo(req.repositoryUrl(), req.commit(), INDEXER, parser.description(),
                        builtins.phpVersion(), createdAt),
                allFiles, facts);
        Path schemaCopy = GleanSchema.writeTo(out.resolve("schema"));
        deleteRecursively(out.resolve("work").resolve("ast"));
        return new PreparedIndex(db, out, factFile, schemaCopy, allFiles.size(), phpFiles.size(), errorFiles,
                new TreeMap<>(counts), resolutions, builtins.phpVersion());
    }

    /** Creates and finishes the Glean database from a prepared fact batch, then writes summary and provenance. */
    public IndexResult ingest(IndexRequest req, PreparedIndex p) throws IOException {
        GleanDb db = p.db();
        Path out = p.outputDir();
        Path factFile = p.factFile();
        Path schemaCopy = p.schemaDir();
        Path checkout = req.checkout().toAbsolutePath().normalize();
        if (req.replace() && glean.exists(db)) {
            glean.delete(db);
        }
        Map<String, String> props = new LinkedHashMap<>();
        props.put("featureslice.repository", req.repositoryUrl());
        props.put("featureslice.commit", req.commit());
        props.put("featureslice.indexer", INDEXER);
        glean.create(db, List.of(factFile), props);

        IndexResult result = new IndexResult(db, out, p.filesIndexed(), p.phpFilesParsed(), p.parseErrorFiles(),
                p.factCounts(), p.resolutionCounts());
        Path summary = out.resolve("summary.json");
        Json.mapper().writeValue(summary.toFile(), result);

        ProvenanceManifest prov = new ProvenanceManifest("Glean index of " + req.repositoryUrl() + " @ "
                + req.commit(), featuresliceVersion)
                .putEnvironment("target.repository", req.repositoryUrl())
                .putEnvironment("target.commit", req.commit())
                .putEnvironment("target.checkout", checkout.toString())
                .putEnvironment("glean.db", db.toString())
                .putEnvironment("glean.client", glean.version())
                .putEnvironment("parser", parser.description())
                .putEnvironment("php.version", p.phpVersion())
                .putEnvironment("php.executable", php.executable());
        prov.addArtifact(new ArtifactRecord("facts.json", ArtifactKind.GENERATED, ProvenanceManifest.sha256(factFile),
                req.repositoryUrl() + "@" + req.commit(), INDEXER, List.of("git ls-files @" + req.commit()),
                Map.of("facts", Long.toString(p.factCounts().values().stream().mapToLong(Long::longValue).sum()))));
        for (Path s : List.of(schemaCopy.resolve("fsphp.angle"), schemaCopy.resolve("all.angle"))) {
            prov.addArtifact(new ArtifactRecord(out.relativize(s).toString(), ArtifactKind.FEATURESLICE_RESOURCE,
                    ProvenanceManifest.sha256(s), "classpath:featureslice/indexing/glean/schema/" + s.getFileName(),
                    null, List.of(), Map.of()));
        }
        prov.addArtifact(new ArtifactRecord("summary.json", ArtifactKind.GENERATED, ProvenanceManifest.sha256(summary),
                null, INDEXER, List.of("facts.json"), Map.of()));
        prov.writeTo(out);
        return result;
    }

    private static String git(Path dir, String... args) throws IOException {
        List<String> cmd = new ArrayList<>(List.of("git", "-C", dir.toString()));
        cmd.addAll(List.of(args));
        ProcessResult r = ProcessRunner.run(cmd, null);
        if (!r.succeeded()) {
            throw new IOException(String.join(" ", cmd) + " failed: " + r.stderr().trim());
        }
        return r.stdout();
    }

    private static void deleteRecursively(Path p) throws IOException {
        if (!Files.exists(p)) {
            return;
        }
        try (var s = Files.walk(p)) {
            for (Path x : s.sorted(java.util.Comparator.reverseOrder()).toList()) {
                Files.delete(x);
            }
        }
    }
}
