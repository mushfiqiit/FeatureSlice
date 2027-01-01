package featureslice.indexing.glean;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.MappingIterator;
import featureslice.model.Json;
import featureslice.validation.ProcessResult;
import featureslice.validation.ProcessRunner;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * {@link GleanClient} over the {@code glean} command-line tool, run through {@link ProcessBuilder}
 * (via {@link ProcessRunner}) with a local database root ({@code --db-root}) and the FeatureSlice
 * schema directory ({@code --schema dir:...}).
 *
 * <p>Queries are passed as {@code @file} and results read from {@code -o file}, so no Angle text
 * or result goes through shell quoting or mixes with glean's diagnostics.
 */
public final class GleanCliClient implements GleanClient {
    static final Duration CREATE_TIMEOUT = Duration.ofMinutes(90);
    static final Duration QUERY_TIMEOUT = Duration.ofMinutes(15);

    private final GleanLauncher launcher;
    private final Path dbRoot;
    private final Path schemaDir;
    private final Path workDir;
    private final AtomicInteger seq = new AtomicInteger();

    /**
     * @param dbRoot    Glean database root (created if missing)
     * @param schemaDir directory holding the {@code .angle} schema files
     * @param workDir   scratch directory for query files and results
     */
    public GleanCliClient(GleanLauncher launcher, Path dbRoot, Path schemaDir, Path workDir) throws IOException {
        this.launcher = launcher;
        this.dbRoot = dbRoot.toAbsolutePath().normalize();
        this.schemaDir = schemaDir.toAbsolutePath().normalize();
        this.workDir = workDir.toAbsolutePath().normalize();
        Files.createDirectories(this.dbRoot);
        Files.createDirectories(this.workDir);
    }

    public GleanLauncher launcher() {
        return launcher;
    }

    @Override
    public String version() throws IOException {
        ProcessResult r = run(List.of("--help"), List.of(), Duration.ofMinutes(5), false);
        String banner = (r.stdout() + r.stderr()).lines().filter(l -> !l.isBlank()).findFirst().orElse("");
        if (r.exitCode() != 0 && banner.isEmpty()) {
            throw new GleanException("glean --help failed (exit " + r.exitCode() + ")");
        }
        return launcher.description() + " | " + banner.trim();
    }

    @Override
    public void create(GleanDb db, List<Path> factFiles, Map<String, String> properties) throws IOException {
        List<String> args = new ArrayList<>(List.of("create"));
        args.addAll(common());
        args.addAll(List.of("--db", db.toString(), "--finish"));
        properties.forEach((k, v) -> args.addAll(List.of("--property", k + "=" + v)));
        List<Path> mounts = new ArrayList<>();
        for (Path f : factFiles) {
            args.add(launcher.path(f));
            mounts.add(f.toAbsolutePath().getParent());
        }
        run(args, mounts, CREATE_TIMEOUT, true);
    }

    @Override
    public boolean exists(GleanDb db) throws IOException {
        for (JsonNode d : asList(list())) {
            String name = d.path("repo").path("name").asText(d.path("name").asText(""));
            String inst = d.path("repo").path("hash").asText(d.path("instance").asText(""));
            if ((name + "/" + inst).equals(db.toString()) || d.toString().contains("\"" + db + "\"")) {
                return true;
            }
        }
        return false;
    }

    @Override
    public JsonNode list() throws IOException {
        List<String> args = new ArrayList<>(List.of("list"));
        args.addAll(common());
        args.addAll(List.of("--format", "json"));
        ProcessResult r = run(args, List.of(), QUERY_TIMEOUT, true);
        String out = r.stdout().trim();
        return out.isEmpty() ? Json.mapper().createArrayNode() : Json.mapper().readTree(out);
    }

    @Override
    public void delete(GleanDb db) throws IOException {
        List<String> args = new ArrayList<>(List.of("delete"));
        args.addAll(common());
        args.addAll(List.of("--db", db.toString()));
        run(args, List.of(), QUERY_TIMEOUT, true);
    }

    @Override
    public QueryResult query(GleanDb db, String angle, int limit, boolean expand) throws IOException {
        int n = seq.incrementAndGet();
        Path qf = workDir.resolve("query-" + n + ".angle");
        Path out = workDir.resolve("query-" + n + ".out.json");
        Files.writeString(qf, angle, StandardCharsets.UTF_8);
        Files.deleteIfExists(out);
        List<String> args = new ArrayList<>(List.of("query"));
        args.addAll(common());
        args.addAll(List.of("--db", db.toString(), "-o", launcher.path(out)));
        if (limit > 0) {
            args.addAll(List.of("--limit", Integer.toString(limit)));
        }
        if (expand) {
            args.add("--expand");
        }
        args.add("@" + launcher.path(qf));
        ProcessResult r = run(args, List.of(workDir), QUERY_TIMEOUT, true);
        String text = Files.exists(out) ? Files.readString(out, StandardCharsets.UTF_8) : r.stdout();
        return new QueryResult(angle, parseFacts(text), r.stderr());
    }

    /** Parses glean's result output: a JSON array, or a sequence of JSON values (one per fact). */
    static List<JsonNode> parseFacts(String text) throws IOException {
        List<JsonNode> facts = new ArrayList<>();
        String t = text.trim();
        if (t.isEmpty()) {
            return facts;
        }
        try (MappingIterator<JsonNode> it = Json.mapper().readerFor(JsonNode.class).readValues(t)) {
            while (it.hasNext()) {
                JsonNode v = it.next();
                if (v.isArray()) {
                    v.forEach(facts::add);
                } else {
                    facts.add(v);
                }
            }
        }
        return facts;
    }

    private static List<JsonNode> asList(JsonNode n) {
        List<JsonNode> out = new ArrayList<>();
        if (n.isArray()) {
            n.forEach(out::add);
        } else if (n.has("dbs")) {
            n.path("dbs").forEach(out::add);
        } else if (n.isObject()) {
            out.add(n);
        }
        return out;
    }

    private List<String> common() {
        return List.of("--db-root", launcher.path(dbRoot), "--schema", "dir:" + launcher.path(schemaDir));
    }

    private ProcessResult run(List<String> gleanArgs, List<Path> extraMounts, Duration timeout, boolean check)
            throws IOException {
        List<Path> mounts = new ArrayList<>(List.of(dbRoot, schemaDir, workDir));
        mounts.addAll(extraMounts);
        List<String> cmd = launcher.command(gleanArgs, mounts);
        ProcessResult r = ProcessRunner.run(cmd, workDir, Map.of(), timeout);
        if (check && !r.succeeded()) {
            throw new GleanException("glean " + gleanArgs.get(0) + " failed (exit " + r.exitCode()
                    + (r.timedOut() ? ", timed out" : "") + "): " + tail(r.stderr() + r.stdout()));
        }
        return r;
    }

    private static String tail(String s) {
        String t = s.trim();
        return t.length() <= 4000 ? t : "..." + t.substring(t.length() - 4000);
    }
}
