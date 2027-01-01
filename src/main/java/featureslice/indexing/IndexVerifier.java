package featureslice.indexing;

import com.fasterxml.jackson.databind.JsonNode;
import featureslice.model.Json;
import featureslice.retrieval.FactViews;
import featureslice.retrieval.SourceCodeReader;
import featureslice.retrieval.StructuredRetrieval;
import featureslice.retrieval.TextMatch;
import featureslice.retrieval.TextQuery;
import featureslice.retrieval.TextSearchService;
import featureslice.validation.PhpRuntime;
import featureslice.validation.ProcessResult;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Verifies a Glean index against the original source code by running representative Angle queries
 * and comparing their results with three independent sources: PHP reflection on the original
 * code, the source text at the indexed commit ({@link SourceCodeReader}), and text search
 * ({@link TextSearchService}).
 */
public final class IndexVerifier {
    static final String REFLECT_SCRIPT = "featureslice/indexing/verify/php_reflect.php";

    /** Outcome of one check. */
    public record Check(String name, boolean passed, String angle, int gleanResults, List<String> details) {
        public Check {
            details = List.copyOf(details);
        }
    }

    private final StructuredRetrieval glean;
    private final SourceCodeReader source;
    private final TextSearchService text;
    private final PhpRuntime php;
    private final Path checkout;
    private final String repositoryUrl;
    private final Path workDir;

    public IndexVerifier(StructuredRetrieval glean, SourceCodeReader source, TextSearchService text, PhpRuntime php,
                         Path checkout, String repositoryUrl, Path workDir) {
        this.glean = glean;
        this.source = source;
        this.text = text;
        this.php = php;
        this.checkout = checkout.toAbsolutePath().normalize();
        this.repositoryUrl = repositoryUrl;
        this.workDir = workDir.toAbsolutePath().normalize();
    }

    /** The checks used for HotCRP, centred on the CSV demonstration feature. */
    public List<Check> verifyHotcrp() throws IOException {
        List<Check> checks = new ArrayList<>();
        checks.add(indexIdentity());
        checks.add(declarationsMatchReflection("lib/csv.php", List.of("CsvRow", "CsvParserCommentPrefix", "CsvParser",
                "CsvGenerator")));
        checks.add(declarationsMatchReflection("lib/base.php", List.of()));
        checks.add(declarationTextMatchesSource("lib/csv.php"));
        checks.add(callersMatchTextSearch("simplify_whitespace"));
        checks.add(instantiationsMatchTextSearch("CsvParser"));
        checks.add(subclassesMatchTextSearch("PaperOption"));
        checks.add(includesMatchSource("src/init.php"));
        checks.add(dynamicReferencesAreDynamicInSource());
        return checks;
    }

    // -------------------------------------------------------------------- checks

    Check indexIdentity() throws IOException {
        JsonNode info = glean.indexInfo();
        List<String> d = new ArrayList<>();
        boolean ok = info != null && info.path("commit").asText().equals(source.commit())
                && info.path("repository").asText().equals(repositoryUrl)
                && glean.db().instance().equals(source.commit());
        d.add("db=" + glean.db() + " indexInfo=" + info);
        return new Check("index is associated with the checkout commit", ok, StructuredRetrieval.indexInfoQuery(),
                info == null ? 0 : 1, d);
    }

    /** Glean declarations in a file vs PHP reflection of the same file loaded through HotCRP's bootstrap. */
    Check declarationsMatchReflection(String file, List<String> classes) throws IOException {
        List<FactViews.DeclarationView> decls = glean.declarationsInFile(file);
        Map<String, FactViews.DeclarationView> byQname = new HashMap<>();
        for (FactViews.DeclarationView v : decls) {
            byQname.put(v.qname().toLowerCase(Locale.ROOT), v);
        }
        JsonNode refl = reflect(file, classes);
        List<String> problems = new ArrayList<>();
        int compared = 0;
        for (JsonNode c : refl.path("classes")) {
            String cn = c.path("name").asText();
            compared += compareRange("class " + cn, byQname.get(cn.toLowerCase(Locale.ROOT)), c, file, problems);
            for (JsonNode m : c.path("methods")) {
                String q = cn + "::" + m.path("name").asText();
                compared += compareRange("method " + q, byQname.get(q.toLowerCase(Locale.ROOT)), m, file, problems);
            }
            for (JsonNode p : c.path("properties")) {
                compared++;
                if (!byQname.containsKey((cn + "::$" + p.asText()).toLowerCase(Locale.ROOT))) {
                    problems.add("property " + cn + "::$" + p.asText() + " missing from Glean");
                }
            }
            for (JsonNode k : c.path("constants")) {
                compared++;
                if (!byQname.containsKey((cn + "::" + k.asText()).toLowerCase(Locale.ROOT))) {
                    problems.add("constant " + cn + "::" + k.asText() + " missing from Glean");
                }
            }
        }
        for (JsonNode f : refl.path("functions")) {
            compared += compareRange("function " + f.path("name").asText(),
                    byQname.get(f.path("name").asText().toLowerCase(Locale.ROOT)), f, file, problems);
        }
        // Reverse direction: every Glean class-like, method and function in the file is known to PHP.
        Set<String> reflected = new TreeSet<>();
        for (JsonNode c : refl.path("classes")) {
            reflected.add(c.path("name").asText().toLowerCase(Locale.ROOT));
            for (JsonNode m : c.path("methods")) {
                reflected.add((c.path("name").asText() + "::" + m.path("name").asText()).toLowerCase(Locale.ROOT));
            }
        }
        for (JsonNode f : refl.path("functions")) {
            reflected.add(f.path("name").asText().toLowerCase(Locale.ROOT));
        }
        boolean classesGiven = !classes.isEmpty();
        for (FactViews.DeclarationView v : decls) {
            boolean relevant = v.kind().equals("function_") || (classesGiven
                    && (v.kind().equals("class_") || v.kind().equals("method")));
            if (relevant && !reflected.contains(v.qname().toLowerCase(Locale.ROOT))) {
                problems.add(v.kind() + " " + v.qname() + " in Glean but not reported by PHP reflection");
            }
        }
        List<String> details = new ArrayList<>();
        details.add(compared + " reflected declarations compared; " + decls.size() + " Glean declarations in " + file);
        details.addAll(problems);
        return new Check("declarations in " + file + " match PHP reflection", problems.isEmpty() && compared > 0,
                StructuredRetrieval.declarationsInFileQuery(file), decls.size(), details);
    }

    /**
     * Reflection reports a method's start at its {@code function} line; Glean's range starts at its
     * first attribute. They agree if the lines in between are only attributes or comments.
     */
    private int compareRange(String what, FactViews.DeclarationView v, JsonNode refl, String file, List<String> problems)
            throws IOException {
        if (v == null) {
            problems.add(what + " missing from Glean");
            return 1;
        }
        int rs = refl.path("startLine").asInt();
        int re = refl.path("endLine").asInt();
        if (v.endLine() != re || v.startLine() > rs) {
            problems.add(what + ": Glean " + v.startLine() + "-" + v.endLine() + ", reflection " + rs + "-" + re);
        } else if (v.startLine() < rs) {
            for (String l : source.lines(file, v.startLine(), rs - 1)) {
                String t = l.strip();
                if (!(t.isEmpty() || t.startsWith("#[") || t.startsWith("//") || t.startsWith("/*") || t.startsWith("*")
                        || t.endsWith("]"))) {
                    problems.add(what + ": non-attribute line before reflection start: " + t);
                    break;
                }
            }
        }
        return 1;
    }

    /** Every Glean declaration's start lines contain its name in the source text at the commit. */
    Check declarationTextMatchesSource(String file) throws IOException {
        List<FactViews.DeclarationView> decls = glean.declarationsInFile(file);
        List<String> problems = new ArrayList<>();
        for (FactViews.DeclarationView v : decls) {
            String name = v.kind().equals("property") ? "$" + v.name() : v.name();
            String span = String.join("\n", source.lines(file, v.startLine(), Math.min(v.endLine(), v.startLine() + 4)));
            Pattern p = switch (v.kind()) {
                case "method", "function_" -> Pattern.compile("function\\s+&?" + Pattern.quote(name) + "\\s*\\(");
                case "class_" -> Pattern.compile("class\\s+" + Pattern.quote(name) + "\\b");
                default -> Pattern.compile(Pattern.quote(name) + "\\b");
            };
            if (!p.matcher(span).find()) {
                problems.add(v.kind() + " " + v.qname() + " not found at " + file + ":" + v.startLine());
            }
        }
        List<String> details = new ArrayList<>();
        details.add(decls.size() + " declarations checked against source text at " + source.commit());
        details.addAll(problems);
        return new Check("declaration locations in " + file + " match the source text", problems.isEmpty()
                && !decls.isEmpty(), StructuredRetrieval.declarationsInFileQuery(file), decls.size(), details);
    }

    /** Calls resolved to a function (Glean) vs textual call sites found by text search. */
    Check callersMatchTextSearch(String function) throws IOException {
        List<FactViews.ReferenceView> calls = glean.callsTo(function);
        Set<String> gleanSites = new TreeSet<>();
        for (FactViews.ReferenceView r : calls) {
            gleanSites.add(r.file() + ":" + r.line());
        }
        Set<String> textSites = new TreeSet<>();
        Pattern call = Pattern.compile("(?<![\\w$>:])" + Pattern.quote(function) + "\\s*\\(");
        for (TextMatch m : text.search(TextQuery.regex(function + "[[:space:]]*\\(").words())) {
            if (!m.path().endsWith(".php")) {
                continue;
            }
            String code = stripPhpLineComment(m.text());
            Matcher mm = call.matcher(code);
            if (mm.find() && !code.substring(0, mm.start()).matches(".*\\bfunction\\s+&?$")) {
                textSites.add(m.path() + ":" + m.line());
            }
        }
        return compareSets("calls to " + function + "() match text search", StructuredRetrieval.callsToQuery(function),
                calls.size(), gleanSites, textSites);
    }

    Check instantiationsMatchTextSearch(String cls) throws IOException {
        List<FactViews.ReferenceView> news = glean.instantiationsOf(cls);
        Set<String> gleanSites = new TreeSet<>();
        for (FactViews.ReferenceView r : news) {
            gleanSites.add(r.file() + ":" + r.line());
        }
        Set<String> textSites = new TreeSet<>();
        for (TextMatch m : text.search(TextQuery.regex("new[[:space:]]+\\\\?" + cls + "\\b"))) {
            if (m.path().endsWith(".php") && !stripPhpLineComment(m.text()).isBlank()
                    && stripPhpLineComment(m.text()).matches(".*new\\s+\\\\?" + cls + "\\b.*")) {
                textSites.add(m.path() + ":" + m.line());
            }
        }
        return compareSets("instantiations of " + cls + " match text search",
                StructuredRetrieval.instantiationsOfQuery(cls), news.size(), gleanSites, textSites);
    }

    Check subclassesMatchTextSearch(String cls) throws IOException {
        List<FactViews.DeclarationView> subs = glean.subclasses(cls);
        Set<String> gleanNames = new TreeSet<>();
        for (FactViews.DeclarationView v : subs) {
            gleanNames.add(v.qname());
        }
        Set<String> textNames = new TreeSet<>();
        Pattern p = Pattern.compile("class\\s+(\\w+)\\s+extends\\s+\\\\?" + Pattern.quote(cls) + "\\b");
        for (TextMatch m : text.search(TextQuery.regex("extends[[:space:]]+\\\\?" + cls + "\\b"))) {
            Matcher mm = p.matcher(m.text());
            if (m.path().endsWith(".php") && mm.find()) {
                textNames.add(mm.group(1));
            }
        }
        return compareSets("direct subclasses of " + cls + " match text search", StructuredRetrieval.subclassesQuery(cls),
                subs.size(), gleanNames, textNames);
    }

    /** Include facts of a file vs its include statements in the source text. */
    Check includesMatchSource(String file) throws IOException {
        List<JsonNode> incs = glean.includesFrom(file);
        Set<String> gleanLines = new TreeSet<>();
        List<String> details = new ArrayList<>();
        for (JsonNode f : incs) {
            JsonNode k = FactViews.key(f);
            int line = k.path("location").path("startLine").asInt();
            gleanLines.add(file + ":" + line);
            details.add(line + ": " + k.path("expression").asText() + " -> "
                    + FactViews.enumName(k.path("resolution"), featureslice.indexing.php.Resolution.class) + " "
                    + FactViews.stringKey(FactViews.just(k.path("target"))));
        }
        Set<String> textLines = new TreeSet<>();
        Pattern inc = Pattern.compile("\\b(require|include)(_once)?\\b");
        List<String> all = source.lines(file, 1, Integer.MAX_VALUE);
        for (int i = 0; i < all.size(); i++) {
            String code = stripPhpLineComment(all.get(i));
            if (inc.matcher(code).find() && !code.strip().startsWith("*")) {
                textLines.add(file + ":" + (i + 1));
            }
        }
        Check c = compareSets("includes in " + file + " match the source text", StructuredRetrieval.includesFromQuery(file),
                incs.size(), gleanLines, textLines);
        List<String> d = new ArrayList<>(c.details());
        d.addAll(details);
        return new Check(c.name(), c.passed(), c.angle(), c.gleanResults(), d);
    }

    /** Dynamic function calls in Glean are calls through a variable or expression in the source. */
    Check dynamicReferencesAreDynamicInSource() throws IOException {
        String angle = StructuredRetrieval.referencesWithResolutionQuery("functionCall", "dynamic");
        List<FactViews.ReferenceView> refs = glean.run(angle).facts().stream().map(FactViews::reference).toList();
        List<String> problems = new ArrayList<>();
        int checked = 0;
        for (FactViews.ReferenceView r : refs) {
            if (checked >= 200) {
                break;
            }
            checked++;
            String line = source.line(r.file(), r.line());
            int col = Math.max(0, Math.min(line.length(), r.column() - 1));
            String at = line.substring(col);
            if (!(at.startsWith("$") || at.startsWith("(") || at.startsWith("[") || at.startsWith("call_user_func"))) {
                problems.add(r.file() + ":" + r.line() + ":" + r.column() + " " + at.strip());
            }
        }
        List<String> d = new ArrayList<>();
        d.add(refs.size() + " dynamic function calls; " + checked + " checked against source text");
        d.addAll(problems);
        return new Check("dynamic function calls are variable/expression calls in the source",
                problems.isEmpty() && !refs.isEmpty(), angle, refs.size(), d);
    }

    // -------------------------------------------------------------------- helpers

    private static Check compareSets(String name, String angle, int gleanResults, Set<String> gleanSet,
                                     Set<String> textSet) {
        Set<String> missing = new TreeSet<>(textSet);
        missing.removeAll(gleanSet);
        Set<String> extra = new TreeSet<>(gleanSet);
        extra.removeAll(textSet);
        List<String> d = new ArrayList<>();
        d.add("glean=" + gleanSet.size() + " text=" + textSet.size() + " common="
                + (gleanSet.size() - extra.size()));
        missing.forEach(m -> d.add("in source text, not in Glean: " + m));
        extra.forEach(e -> d.add("in Glean, not in source text: " + e));
        return new Check(name, missing.isEmpty() && extra.isEmpty() && !gleanSet.isEmpty(), angle, gleanResults, d);
    }

    /** Removes a trailing {@code //} or {@code #} comment (ignoring ones inside simple string literals). */
    static String stripPhpLineComment(String line) {
        boolean sq = false;
        boolean dq = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '\\') {
                i++;
            } else if (c == '\'' && !dq) {
                sq = !sq;
            } else if (c == '"' && !sq) {
                dq = !dq;
            } else if (!sq && !dq && (c == '#' && (i + 1 >= line.length() || line.charAt(i + 1) != '[')
                    || (c == '/' && i + 1 < line.length() && line.charAt(i + 1) == '/'))) {
                return line.substring(0, i);
            }
        }
        String t = line.strip();
        return t.startsWith("*") || t.startsWith("/*") ? "" : line;
    }

    private JsonNode reflect(String file, List<String> classes) throws IOException {
        Files.createDirectories(workDir);
        Path script = workDir.resolve("php_reflect.php");
        try (InputStream in = IndexVerifier.class.getClassLoader().getResourceAsStream(REFLECT_SCRIPT)) {
            if (in == null) {
                throw new IOException("Missing resource " + REFLECT_SCRIPT);
            }
            Files.write(script, in.readAllBytes());
        }
        List<String> args = new ArrayList<>(List.of(script.toString(), checkout.toString(), file));
        args.addAll(classes);
        ProcessResult r = php.run(args, workDir);
        if (!r.succeeded()) {
            throw new IOException("php_reflect.php failed: " + r.stderr());
        }
        return Json.mapper().readTree(r.stdout());
    }
}
