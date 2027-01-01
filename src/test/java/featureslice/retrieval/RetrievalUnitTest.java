package featureslice.retrieval;

import featureslice.hotcrp.HotcrpLayout;
import featureslice.indexing.IndexVerifierTestAccess;
import featureslice.indexing.php.DeclarationKind;
import featureslice.indexing.php.FileCategory;
import featureslice.model.Json;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RetrievalUnitTest {
    @Test
    void angleStringsAreEscaped() {
        assertEquals("\"dmp\\\\diff_match_patch\"", Angle.string("dmp\\diff_match_patch"));
        assertEquals("\"a\\\"b\\nc\"", Angle.string("a\"b\nc"));
        assertEquals("fsphp.Declaration.1 { qname = \"CsvParser::next_row\" }",
                StructuredRetrieval.declarationQuery("CsvParser::next_row"));
        assertTrue(StructuredRetrieval.callsToQuery("f").contains("fsphp.ReferenceTarget.1 { target = D, reference = R }"));
        assertEquals("fsphp.Include.1 { target = { just = \"lib/base.php\" } }",
                StructuredRetrieval.includersOfQuery("lib/base.php"));
    }

    @Test
    void factViewsDecodeExpandedAndCompactForms() throws Exception {
        var expanded = Json.mapper().readTree("{\"id\":7,\"key\":{\"qname\":\"A::m\",\"name\":\"m\",\"kind\":\"method\","
                + "\"location\":{\"file\":{\"id\":3,\"key\":\"a.php\"},\"startLine\":4,\"endLine\":9},"
                + "\"container\":{\"just\":{\"id\":6,\"key\":{\"qname\":\"A\"}}}}}");
        var v = FactViews.declaration(expanded);
        assertEquals("A::m", v.qname());
        assertEquals("method", v.kind());
        assertEquals("a.php", v.file());
        assertEquals("A", v.container());
        var compact = Json.mapper().readTree("{\"id\":8,\"key\":{\"qname\":\"A\",\"kind\":0,\"location\":{\"file\":3}}}");
        assertEquals("class_", FactViews.declaration(compact).kind());
        assertEquals("classConstant", FactViews.gleanName(DeclarationKind.CLASS_CONSTANT));
        assertEquals("function_", FactViews.gleanName(DeclarationKind.FUNCTION));
    }

    @Test
    void hotcrpLayoutCategoriesAndPathHelpers() {
        HotcrpLayout l = new HotcrpLayout();
        assertEquals(FileCategory.SOURCE, l.category("lib/csv.php"));
        assertEquals(FileCategory.TEST, l.category("test/t_unit.php"));
        assertEquals(FileCategory.CONFIG, l.category("etc/pages.json"));
        assertEquals(FileCategory.DOCUMENTATION, l.category("devel/manual/index.md"));
        assertEquals(FileCategory.ASSET, l.category("scripts/script.js"));
        assertEquals("lib/base.php", l.evaluatePathCall("siteloader", "resolve", "lib/base.php").orElseThrow());
        assertTrue(l.evaluatePathCall("other", "resolve", "x").isEmpty());
        assertEquals("", l.evaluatePathProperty("siteloader", "root").orElseThrow());
    }

    @Test
    void phpLineCommentsAreStripped() {
        assertEquals("f($a); ", IndexVerifierTestAccess.strip("f($a); // simplify_whitespace(x)"));
        assertEquals("$s = \"// not a comment\";", IndexVerifierTestAccess.strip("$s = \"// not a comment\";"));
        assertEquals("", IndexVerifierTestAccess.strip("  * simplify_whitespace() in a docblock"));
        assertEquals("#[Attr] function f() {}", IndexVerifierTestAccess.strip("#[Attr] function f() {}"));
    }

    @Test
    void gitReaderAndSearchServeTheCommitNotTheWorkingTree(@TempDir Path tmp) throws Exception {
        Path repo = tmp.resolve("r");
        Files.createDirectories(repo.resolve("lib"));
        git(repo, "init", "--quiet");
        Files.writeString(repo.resolve("lib/a.php"), "<?php\nfunction alpha() {}\nalpha();\n");
        Files.writeString(repo.resolve("README.md"), "alpha is documented here\n");
        git(repo, "add", ".");
        git(repo, "-c", "user.name=t", "-c", "user.email=t@example.invalid", "commit", "--quiet", "-m", "one");
        String commit = git(repo, "rev-parse", "HEAD").trim();
        Files.writeString(repo.resolve("lib/a.php"), "<?php\n// changed in working tree\n");

        GitSourceCodeReader reader = new GitSourceCodeReader(repo, commit);
        assertEquals("function alpha() {}", reader.line("lib/a.php", 2));
        assertEquals(List.of("function alpha() {}", "alpha();"), reader.lines("lib/a.php", 2, 3));
        assertThrows(IllegalArgumentException.class, () -> reader.read("../etc/passwd"));

        GitGrepTextSearchService search = new GitGrepTextSearchService(repo, commit, new HotcrpLayout());
        List<TextMatch> all = search.search(TextQuery.literal("alpha"));
        assertEquals(3, all.size());
        List<TextMatch> docs = search.search(TextQuery.literal("alpha").inCategories(Set.of(FileCategory.DOCUMENTATION)));
        assertEquals(1, docs.size());
        assertEquals("README.md", docs.get(0).path());
        assertEquals(1, docs.get(0).column());
        assertEquals(0, search.search(TextQuery.literal("changed in working tree")).size());
        assertEquals(1, search.search(TextQuery.regex("alpha\\(\\);")).size());
    }

    private static String git(Path dir, String... args) throws Exception {
        var cmd = new java.util.ArrayList<>(List.of("git", "-C", dir.toString()));
        cmd.addAll(List.of(args));
        var r = featureslice.validation.ProcessRunner.run(cmd, null);
        if (!r.succeeded()) {
            throw new AssertionError(r.stderr());
        }
        return r.stdout();
    }
}
