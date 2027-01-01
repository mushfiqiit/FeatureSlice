package featureslice.indexing.glean;

import com.fasterxml.jackson.databind.JsonNode;
import featureslice.indexing.php.DeclarationKind;
import featureslice.indexing.php.FileCategory;
import featureslice.indexing.php.FileFacts;
import featureslice.indexing.php.IncludeKind;
import featureslice.indexing.php.PhpDeclaration;
import featureslice.indexing.php.PhpInclude;
import featureslice.indexing.php.PhpReference;
import featureslice.indexing.php.ReferenceKind;
import featureslice.indexing.php.Resolution;
import featureslice.indexing.php.SourceLocation;
import featureslice.model.Json;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GleanFactWriterTest {
    @Test
    void writesOrderedBatchWithEarlierReferencesOnly(@TempDir Path dir) throws Exception {
        FileFacts f = new FileFacts("a.php", "abc", 10, 100, FileCategory.SOURCE, 0);
        SourceLocation l = new SourceLocation("a.php", 2, 1, 4, 1);
        PhpDeclaration cls = new PhpDeclaration("A", "A", DeclarationKind.CLASS, l, null, List.of());
        PhpDeclaration m = new PhpDeclaration("A::m", "m", DeclarationKind.METHOD, l, cls, List.of("public"));
        f.declarations.addAll(List.of(cls, m));
        PhpReference call = new PhpReference(ReferenceKind.METHOD_CALL, List.of("m"), "m", "$this", l, m, cls,
                PhpReference.ScopeKind.THIS, null, false);
        call.resolution = Resolution.RESOLVED;
        call.targets.add(m);
        call.argumentCount = 2;
        f.references.add(call);
        f.includes.add(new PhpInclude("a.php", IncludeKind.REQUIRE_ONCE, "\"b.php\"", l, null, Resolution.RESOLVED, "b.php"));
        f.includes.add(new PhpInclude("a.php", IncludeKind.INCLUDE, "$x", l, null, Resolution.DYNAMIC, null));

        Path out = dir.resolve("facts.json");
        Map<String, Long> counts = new GleanFactWriter().write(out,
                new GleanFactWriter.IndexInfo("repo", "c0ffee", "idx", "parser", "8.6", "now"),
                List.of("a.php", "b.php"), List.of(f));
        assertEquals(1L, counts.get("fsphp.Call.1"));
        assertEquals(2L, counts.get("fsphp.Declaration.1"));

        JsonNode batch = Json.mapper().readTree(out.toFile());
        List<String> order = new ArrayList<>();
        Set<Long> defined = new HashSet<>();
        for (JsonNode group : batch) {
            String pred = group.path("predicate").asText();
            order.add(pred);
            assertTrue(pred.matches("fsphp\\.[A-Za-z]+\\.1"), pred);
            for (JsonNode fact : group.path("facts")) {
                assertNoForwardReferences(pred, fact.path("key"), defined);
                if (fact.has("id")) {
                    assertTrue(defined.add(fact.get("id").asLong()), "duplicate id");
                }
            }
        }
        assertTrue(order.indexOf("fsphp.File.1") < order.indexOf("fsphp.Declaration.1"));
        assertTrue(order.indexOf("fsphp.Declaration.1") < order.indexOf("fsphp.Reference.1"));
        assertTrue(order.indexOf("fsphp.Reference.1") < order.indexOf("fsphp.Call.1"));

        JsonNode decls = group(batch, "fsphp.Declaration.1");
        assertFalse(decls.get(0).path("key").has("container"), "maybe omitted when absent");
        assertEquals(decls.get(0).path("id").asLong(), decls.get(1).path("key").path("container").asLong());
        assertEquals(DeclarationKind.METHOD.ordinal(), decls.get(1).path("key").path("kind").asInt());
        JsonNode includes = group(batch, "fsphp.Include.1");
        assertTrue(includes.get(0).path("key").has("target"));
        assertFalse(includes.get(1).path("key").has("target"));
        assertEquals(Resolution.DYNAMIC.ordinal(), includes.get(1).path("key").path("resolution").asInt());
        assertEquals("c0ffee", group(batch, "fsphp.IndexInfo.1").get(0).path("key").path("commit").asText());
    }

    private static JsonNode group(JsonNode batch, String pred) {
        for (JsonNode g : batch) {
            if (g.path("predicate").asText().equals(pred)) {
                return g.path("facts");
            }
        }
        throw new AssertionError("missing " + pred);
    }

    /** Fields that hold fact ids must point at already-defined facts. */
    private static void assertNoForwardReferences(String pred, JsonNode key, Set<Long> defined) {
        for (String field : List.of("file", "container", "declaration", "member", "enclosing", "reference", "target",
                "child", "parent", "inheritance", "anonymousClass")) {
            JsonNode v = key.path(field);
            if (v.isNumber()) {
                assertTrue(defined.contains(v.asLong()), pred + "." + field + " -> " + v + " not yet defined");
            }
        }
        for (String arr : List.of("targets", "parents")) {
            key.path(arr).forEach(v -> assertTrue(defined.contains(v.asLong()), pred + "." + arr));
        }
        if (key.has("location")) {
            assertTrue(defined.contains(key.path("location").path("file").asLong()));
        }
    }
}
