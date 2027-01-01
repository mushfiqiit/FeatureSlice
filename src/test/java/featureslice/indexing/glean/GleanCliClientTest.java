package featureslice.indexing.glean;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks the command lines GleanCliClient builds and how it reads results, using a stand-in
 * executable that records its arguments. (Real Glean is exercised by GleanIndexIT.)
 */
class GleanCliClientTest {
    @TempDir Path tmp;

    private Path fakeGlean(String body) throws Exception {
        Path f = tmp.resolve("fake-glean.sh");
        Files.writeString(f, "#!/bin/sh\nprintf '%s\\n' \"$@\" > \"" + tmp.resolve("args.txt") + "\"\n" + body + "\n");
        Files.setPosixFilePermissions(f, PosixFilePermissions.fromString("rwxr-xr-x"));
        return f;
    }

    private List<String> recordedArgs() throws Exception {
        return Files.readAllLines(tmp.resolve("args.txt"));
    }

    private GleanCliClient client(Path exe) throws Exception {
        return new GleanCliClient(new NativeGleanLauncher(exe.toString()), tmp.resolve("db"), tmp.resolve("schema"),
                tmp.resolve("work"));
    }

    @Test
    void createPassesDbRootSchemaDbPropertiesAndFiles() throws Exception {
        GleanCliClient c = client(fakeGlean("exit 0"));
        Path facts = tmp.resolve("facts.json");
        Files.writeString(facts, "[]");
        c.create(new GleanDb("hotcrp", "abc123"), List.of(facts), Map.of("featureslice.commit", "abc123"));
        List<String> a = recordedArgs();
        assertEquals("create", a.get(0));
        assertEquals(tmp.resolve("db").toString(), a.get(a.indexOf("--db-root") + 1));
        assertEquals("dir:" + tmp.resolve("schema"), a.get(a.indexOf("--schema") + 1));
        assertEquals("hotcrp/abc123", a.get(a.indexOf("--db") + 1));
        assertTrue(a.contains("--finish"));
        assertEquals("featureslice.commit=abc123", a.get(a.indexOf("--property") + 1));
        assertEquals(facts.toString(), a.get(a.size() - 1));
    }

    @Test
    void queryWritesAngleToFileAndReadsOutputFile() throws Exception {
        // The stand-in writes two facts, one per line, to the -o file.
        String body = "out=''; prev=''; for a in \"$@\"; do [ \"$prev\" = '-o' ] && out=\"$a\"; prev=\"$a\"; done\n"
                + "printf '{\"id\":1,\"key\":{\"qname\":\"A\"}}\\n{\"id\":2,\"key\":{\"qname\":\"B\"}}\\n' > \"$out\"";
        GleanCliClient c = client(fakeGlean(body));
        var r = c.query(new GleanDb("hotcrp", "abc123"), "fsphp.Declaration.1 { qname = \"A\" }", 10, true);
        assertEquals(2, r.facts().size());
        assertEquals("B", r.facts().get(1).path("key").path("qname").asText());
        List<String> a = recordedArgs();
        assertEquals("query", a.get(0));
        assertEquals("10", a.get(a.indexOf("--limit") + 1));
        assertTrue(a.contains("--expand"));
        String qarg = a.get(a.size() - 1);
        assertTrue(qarg.startsWith("@"));
        assertEquals("fsphp.Declaration.1 { qname = \"A\" }", Files.readString(Path.of(qarg.substring(1))));
    }

    @Test
    void failuresCarryGleanOutput() throws Exception {
        GleanCliClient c = client(fakeGlean("echo 'schema error: no such predicate' >&2; exit 3"));
        GleanException e = assertThrows(GleanException.class,
                () -> c.query(new GleanDb("hotcrp", "abc123"), "x", 0, false));
        assertTrue(e.getMessage().contains("no such predicate"));
        assertTrue(e.getMessage().contains("exit 3"));
    }

    @Test
    void parsesArrayAndStreamOutputs() throws Exception {
        assertEquals(2, GleanCliClient.parseFacts("[{\"id\":1},{\"id\":2}]").size());
        assertEquals(2, GleanCliClient.parseFacts("{\"id\":1}\n{\n  \"id\": 2\n}\n").size());
        assertEquals(0, GleanCliClient.parseFacts("  \n").size());
    }

    @Test
    void dockerLauncherMountsHostPathsAtSamePath() {
        var l = new DockerGleanLauncher("docker", "img@sha256:abc", "linux/amd64");
        List<String> cmd = l.command(List.of("list"), List.of(Path.of("/tmp/x"), Path.of("/tmp/x")));
        assertEquals(List.of("docker", "run", "--rm", "-i", "--platform", "linux/amd64", "-v", "/tmp/x:/tmp/x",
                "--entrypoint", "glean", "img@sha256:abc", "list"), cmd);
        assertTrue(GleanLaunchers.parse("docker-amd64:img").description().contains("linux/amd64"));
        assertTrue(GleanLaunchers.parse("native:/opt/glean").description().startsWith("native:"));
        assertThrows(IllegalArgumentException.class, () -> GleanLaunchers.parse(null));
    }

    @Test
    void dbNamesAreValidated() {
        assertEquals("hotcrp/abc", GleanDb.parse("hotcrp/abc").toString());
        assertThrows(IllegalArgumentException.class, () -> GleanDb.parse("bad"));
        assertThrows(IllegalArgumentException.class, () -> new GleanDb("a b", "c"));
    }
}
