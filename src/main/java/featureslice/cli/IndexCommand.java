package featureslice.cli;

import featureslice.hotcrp.HotcrpLayout;
import featureslice.hotcrp.HotcrpTarget;
import featureslice.indexing.GleanPhpRepositoryIndexer;
import featureslice.indexing.IndexRequest;
import featureslice.indexing.IndexResult;
import featureslice.indexing.IndexVerifier;
import featureslice.indexing.glean.GleanCliClient;
import featureslice.indexing.glean.GleanDb;
import featureslice.indexing.glean.GleanLaunchers;
import featureslice.indexing.glean.GleanSchema;
import featureslice.indexing.glean.QueryResult;
import featureslice.indexing.php.AntlrPhpSyntaxChecker;
import featureslice.indexing.php.FileCategory;
import featureslice.indexing.php.NikicPhpAstParser;
import featureslice.indexing.php.PhpAstParser;
import featureslice.indexing.php.PhpParserTool;
import featureslice.indexing.php.SyntaxError;
import featureslice.model.CheckoutStatus;
import featureslice.model.Json;
import featureslice.model.TargetDescriptor;
import featureslice.retrieval.GitGrepTextSearchService;
import featureslice.retrieval.GitSourceCodeReader;
import featureslice.retrieval.StructuredRetrieval;
import featureslice.retrieval.TextMatch;
import featureslice.retrieval.TextQuery;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

@Command(name = "index", mixinStandardHelpOptions = true,
        description = "Index the pinned HotCRP checkout into Glean and query it.",
        subcommands = {IndexCommand.Setup.class, IndexCommand.ParserCheck.class, IndexCommand.Build.class,
                IndexCommand.Query.class, IndexCommand.Search.class, IndexCommand.Source.class,
                IndexCommand.Verify.class})
final class IndexCommand implements Runnable {
    @CommandLine.Spec
    CommandLine.Model.CommandSpec spec;

    @Override
    public void run() {
        spec.commandLine().usage(spec.commandLine().getOut());
    }

    /** Options shared by index subcommands. */
    static final class IndexOptions {
        @Option(names = "--glean", paramLabel = "SPEC",
                description = "Glean launcher: native:/path/to/glean | docker:IMAGE | docker-amd64:IMAGE "
                        + "(default: $" + GleanLaunchers.ENV_VAR + ").")
        String glean;

        @Option(names = "--workspace", paramLabel = "DIR", defaultValue = "workspace",
                description = "Generated artifacts and the Glean database root (default: ${DEFAULT-VALUE}).")
        Path workspace;

        @Option(names = "--php-parser", paramLabel = "DIR",
                description = "nikic/PHP-Parser checkout (default: upstream/php-parser).")
        Path phpParser;

        Path dbRoot() {
            return workspace.resolve("glean/db").toAbsolutePath().normalize();
        }

        Path schemaDir() throws IOException {
            return GleanSchema.writeTo(workspace.resolve("glean/schema").toAbsolutePath().normalize());
        }

        Path workDir() {
            return workspace.resolve("glean/work").toAbsolutePath().normalize();
        }

        GleanCliClient client() throws IOException {
            return new GleanCliClient(GleanLaunchers.parse(GleanLaunchers.configured(glean)), dbRoot(), schemaDir(),
                    workDir());
        }

        PhpParserTool parserTool() {
            return new PhpParserTool(phpParser != null ? phpParser : PhpParserTool.DEFAULT_DIR);
        }
    }

    static GleanDb dbFor(TargetDescriptor t) {
        return new GleanDb(t.name(), t.commit());
    }

    static CheckoutStatus requirePristine(CommonOptions common, TargetDescriptor t) throws IOException {
        CheckoutStatus st = common.hotcrpCheckout().verify(t.commit());
        if (!st.ok()) {
            throw new IOException("HotCRP checkout failed verification (run `featureslice hotcrp verify`): " + st);
        }
        return st;
    }

    @Command(name = "setup", mixinStandardHelpOptions = true,
            description = "Fetch the pinned nikic/PHP-Parser used to parse PHP (into upstream/php-parser).")
    static final class Setup implements Callable<Integer> {
        @Mixin IndexOptions opts;
        @CommandLine.Spec CommandLine.Model.CommandSpec spec;

        @Override
        public Integer call() throws Exception {
            PhpParserTool tool = opts.parserTool();
            tool.ensure();
            spec.commandLine().getOut().printf("OK: %s at %s%n", tool.description(), tool.root());
            spec.commandLine().getOut().flush();
            return FeatureSliceCli.EXIT_OK;
        }
    }

    @Command(name = "parser-check", mixinStandardHelpOptions = true,
            description = "Parse every PHP file of the checkout and report syntax errors per parser.")
    static final class ParserCheck implements Callable<Integer> {
        @Mixin CommonOptions common;
        @Mixin IndexOptions opts;
        @CommandLine.Spec CommandLine.Model.CommandSpec spec;

        @Option(names = "--parser", defaultValue = "php-parser", description = "php-parser | antlr (default: ${DEFAULT-VALUE}).")
        String parser;

        @Override
        public Integer call() throws Exception {
            TargetDescriptor t = HotcrpTarget.descriptor();
            requirePristine(common, t);
            Path root = common.hotcrpCheckout().root();
            List<String> files = new ArrayList<>();
            try (var s = Files.walk(root)) {
                s.filter(p -> p.toString().endsWith(".php") && !root.relativize(p).startsWith(".git"))
                        .forEach(p -> files.add(root.relativize(p).toString()));
            }
            files.sort(null);
            PrintWriter out = spec.commandLine().getOut();
            long t0 = System.nanoTime();
            Map<String, Integer> errors = new LinkedHashMap<>();
            String description;
            if (parser.equals("antlr")) {
                AntlrPhpSyntaxChecker checker = new AntlrPhpSyntaxChecker();
                description = checker.description();
                for (String f : files) {
                    List<SyntaxError> e = checker.check(f, Files.readString(root.resolve(f), StandardCharsets.UTF_8));
                    if (!e.isEmpty()) {
                        errors.put(f + " (first: line " + e.get(0).line() + ": " + e.get(0).message() + ")", e.size());
                    }
                }
            } else {
                PhpAstParser p = new NikicPhpAstParser(common.phpRuntime(), opts.parserTool());
                description = p.description();
                PhpAstParser.ParseRun run = p.parse(root, files, opts.workDir().resolve("parser-check"));
                for (int i = 0; i < run.size(); i++) {
                    var ast = run.read(i);
                    if (!ast.errors().isEmpty()) {
                        errors.put(ast.path() + " (first: line " + ast.errors().get(0).line() + ": "
                                + ast.errors().get(0).message() + ")", ast.errors().size());
                    }
                }
            }
            double secs = (System.nanoTime() - t0) / 1e9;
            errors.forEach((f, n) -> out.printf("  %4d errors  %s%n", n, f));
            out.printf("parser:   %s%nfiles:    %d%nclean:    %d%nerrors:   %d files, %d errors%ntime:     %.1fs%n",
                    description, files.size(), files.size() - errors.size(), errors.size(),
                    errors.values().stream().mapToInt(Integer::intValue).sum(), secs);
            out.flush();
            return errors.isEmpty() ? FeatureSliceCli.EXIT_OK : FeatureSliceCli.EXIT_FAILED;
        }
    }

    @Command(name = "build", mixinStandardHelpOptions = true,
            description = "Parse HotCRP, generate fsphp facts, and create the Glean database <repo>/<commit>.")
    static final class Build implements Callable<Integer> {
        @Mixin CommonOptions common;
        @Mixin IndexOptions opts;
        @CommandLine.Spec CommandLine.Model.CommandSpec spec;

        @Option(names = "--replace", description = "Delete an existing database for this commit first.")
        boolean replace;

        @Option(names = "--facts-only", description = "Generate the fact batch but do not write it into Glean.")
        boolean factsOnly;

        @Override
        public Integer call() throws Exception {
            TargetDescriptor t = HotcrpTarget.descriptor();
            requirePristine(common, t);
            Path out = opts.workspace.resolve("index").resolve(t.name()).resolve(t.commit());
            IndexRequest req = new IndexRequest(t.name(), t.repository(), common.hotcrpCheckout().root(), t.commit(),
                    out, replace);
            PhpAstParser parser = new NikicPhpAstParser(common.phpRuntime(), opts.parserTool());
            PrintWriter w = spec.commandLine().getOut();
            GleanPhpRepositoryIndexer indexer = new GleanPhpRepositoryIndexer(factsOnly ? null : opts.client(), parser,
                    common.phpRuntime(), new HotcrpLayout(), FeatureSliceCli.version());
            GleanPhpRepositoryIndexer.PreparedIndex p = indexer.prepare(req);
            w.printf("facts:       %s%n", p.factFile());
            w.printf("files:       %d (%d PHP, %d with parse errors)%n", p.filesIndexed(), p.phpFilesParsed(),
                    p.parseErrorFiles());
            p.factCounts().forEach((k, v) -> w.printf("  %-28s %,d%n", k, v));
            p.resolutionCounts().entrySet().stream().filter(e -> e.getKey().startsWith("ALL."))
                    .forEach(e -> w.printf("  references %-16s %,d%n", e.getKey().substring(4), e.getValue()));
            if (factsOnly) {
                w.println("status:      facts only (Glean not written)");
                w.flush();
                return FeatureSliceCli.EXIT_OK;
            }
            IndexResult r = indexer.ingest(req, p);
            CheckoutStatus after = common.hotcrpCheckout().verify(t.commit());
            w.printf("glean db:    %s (db root %s)%n", r.db(), opts.dbRoot());
            w.printf("checkout pristine after: %s%n", after.ok());
            w.printf("status:      %s%n", after.ok() ? "OK" : "FAILED");
            w.flush();
            return after.ok() ? FeatureSliceCli.EXIT_OK : FeatureSliceCli.EXIT_FAILED;
        }
    }

    @Command(name = "query", mixinStandardHelpOptions = true,
            description = "Run an Angle query against the HotCRP Glean database and print the facts as JSON.")
    static final class Query implements Callable<Integer> {
        @Mixin IndexOptions opts;
        @CommandLine.Spec CommandLine.Model.CommandSpec spec;

        @Parameters(index = "0", paramLabel = "ANGLE", description = "Angle query (use versioned names, e.g. fsphp.Declaration.1).")
        String angle;

        @Option(names = "--limit", defaultValue = "100", description = "Maximum results (0 = unlimited; default ${DEFAULT-VALUE}).")
        int limit;

        @Option(names = "--no-expand", description = "Print nested facts as ids.")
        boolean noExpand;

        @Override
        public Integer call() throws Exception {
            QueryResult r = opts.client().query(dbFor(HotcrpTarget.descriptor()), angle, limit, !noExpand);
            PrintWriter w = spec.commandLine().getOut();
            for (var f : r.facts()) {
                w.println(Json.mapper().writer().without(com.fasterxml.jackson.databind.SerializationFeature.INDENT_OUTPUT).writeValueAsString(f));
            }
            w.printf("# %d results%n", r.facts().size());
            w.flush();
            return FeatureSliceCli.EXIT_OK;
        }
    }

    @Command(name = "search", mixinStandardHelpOptions = true,
            description = "Text search over every tracked file at the pinned commit (source, tests, config, docs).")
    static final class Search implements Callable<Integer> {
        @Mixin CommonOptions common;
        @CommandLine.Spec CommandLine.Model.CommandSpec spec;

        @Parameters(index = "0", paramLabel = "PATTERN", description = "Extended regular expression (or literal with --fixed).")
        String pattern;

        @Option(names = "--fixed", description = "Literal string match.")
        boolean fixed;

        @Option(names = {"-i", "--ignore-case"}, description = "Case-insensitive.")
        boolean ignoreCase;

        @Option(names = "--category", split = ",", paramLabel = "CAT",
                description = "Restrict to categories: ${COMPLETION-CANDIDATES}.")
        List<FileCategory> categories;

        @Option(names = "--limit", defaultValue = "100", description = "Maximum matches (0 = unlimited; default ${DEFAULT-VALUE}).")
        int limit;

        @Override
        public Integer call() throws Exception {
            TargetDescriptor t = HotcrpTarget.descriptor();
            var svc = new GitGrepTextSearchService(common.hotcrpCheckout().root(), t.commit(), new HotcrpLayout());
            var q = new TextQuery(pattern, fixed, ignoreCase, false,
                    categories == null ? EnumSet.noneOf(FileCategory.class) : EnumSet.copyOf(categories), List.of(), limit);
            PrintWriter w = spec.commandLine().getOut();
            List<TextMatch> ms = svc.search(q);
            for (TextMatch m : ms) {
                w.printf("%s:%d:%d [%s] %s%n", m.path(), m.line(), m.column(), m.category(), m.text().strip());
            }
            w.printf("# %d matches at %s%n", ms.size(), t.commit());
            w.flush();
            return FeatureSliceCli.EXIT_OK;
        }
    }

    @Command(name = "source", mixinStandardHelpOptions = true,
            description = "Print lines of a file exactly as they are at the pinned commit.")
    static final class Source implements Callable<Integer> {
        @Mixin CommonOptions common;
        @CommandLine.Spec CommandLine.Model.CommandSpec spec;

        @Parameters(index = "0", paramLabel = "PATH") String path;
        @Parameters(index = "1", paramLabel = "START", defaultValue = "1") int start;
        @Parameters(index = "2", paramLabel = "END", defaultValue = "2147483647") int end;

        @Override
        public Integer call() throws Exception {
            var reader = new GitSourceCodeReader(common.hotcrpCheckout().root(), HotcrpTarget.descriptor().commit());
            PrintWriter w = spec.commandLine().getOut();
            int n = start;
            for (String l : reader.lines(path, start, end)) {
                w.printf("%6d  %s%n", n++, l);
            }
            w.flush();
            return FeatureSliceCli.EXIT_OK;
        }
    }

    @Command(name = "verify", mixinStandardHelpOptions = true,
            description = "Run representative Angle queries and compare the results with the original source code.")
    static final class Verify implements Callable<Integer> {
        @Mixin CommonOptions common;
        @Mixin IndexOptions opts;
        @CommandLine.Spec CommandLine.Model.CommandSpec spec;

        @Option(names = "--report", paramLabel = "FILE", description = "Also write the checks as JSON.")
        Path report;

        @Override
        public Integer call() throws Exception {
            TargetDescriptor t = HotcrpTarget.descriptor();
            requirePristine(common, t);
            Path root = common.hotcrpCheckout().root();
            IndexVerifier v = new IndexVerifier(new StructuredRetrieval(opts.client(), dbFor(t)),
                    new GitSourceCodeReader(root, t.commit()),
                    new GitGrepTextSearchService(root, t.commit(), new HotcrpLayout()),
                    common.phpRuntime(), root, t.repository(), opts.workDir().resolve("verify"));
            List<IndexVerifier.Check> checks = v.verifyHotcrp();
            PrintWriter w = spec.commandLine().getOut();
            for (IndexVerifier.Check c : checks) {
                w.printf("%s  %s  (%d results)%n", c.passed() ? "PASS" : "FAIL", c.name(), c.gleanResults());
                w.printf("      angle: %s%n", c.angle());
                c.details().stream().limit(12).forEach(d -> w.printf("      %s%n", d));
            }
            boolean ok = checks.stream().allMatch(IndexVerifier.Check::passed);
            w.printf("status: %s (%d/%d checks passed)%n", ok ? "OK" : "FAILED",
                    checks.stream().filter(IndexVerifier.Check::passed).count(), checks.size());
            w.flush();
            if (report != null) {
                Json.mapper().writeValue(report.toFile(), checks);
            }
            return ok ? FeatureSliceCli.EXIT_OK : FeatureSliceCli.EXIT_FAILED;
        }
    }
}
