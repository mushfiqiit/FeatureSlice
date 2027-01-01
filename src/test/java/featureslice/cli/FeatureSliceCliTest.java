package featureslice.cli;

import org.junit.jupiter.api.Test;
import picocli.CommandLine;

import java.io.PrintWriter;
import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FeatureSliceCliTest {
    private static String[] run(String... args) {
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        CommandLine cl = FeatureSliceCli.commandLine();
        cl.setOut(new PrintWriter(out));
        cl.setErr(new PrintWriter(err));
        int code = cl.execute(args);
        return new String[] {Integer.toString(code), out.toString(), err.toString()};
    }

    @Test
    void helpListsSubcommands() {
        String[] r = run("--help");
        assertEquals("0", r[0]);
        assertTrue(r[1].contains("env"));
        assertTrue(r[1].contains("hotcrp"));
    }

    @Test
    void hotcrpHelpListsSubcommands() {
        String[] r = run("hotcrp", "--help");
        assertEquals("0", r[0]);
        for (String sub : new String[] {"fetch", "verify", "inspect", "demo"}) {
            assertTrue(r[1].contains(sub), sub);
        }
    }

    @Test
    void indexHelpListsSubcommands() {
        String[] r = run("index", "--help");
        assertEquals("0", r[0]);
        for (String sub : new String[] {"setup", "parser-check", "build", "query", "search", "source", "verify"}) {
            assertTrue(r[1].contains(sub), sub);
        }
    }

    @Test
    void indexQueryWithoutGleanConfigurationFailsClearly() {
        String[] r = run("index", "query", "--glean", "", "fsphp.File.1 _");
        assertNotEquals("0", r[0]);
    }

    @Test
    void versionIsPrinted() {
        String[] r = run("--version");
        assertEquals("0", r[0]);
        assertTrue(r[1].startsWith("FeatureSlice "));
    }

    @Test
    void unknownCommandFails() {
        assertNotEquals("0", run("no-such-command")[0]);
    }

    @Test
    void envReportsMissingPhp() {
        String[] r = run("env", "--php", "/nonexistent/featureslice-php");
        assertEquals("1", r[0]);
        assertTrue(r[1].contains("FAILED"));
    }
}
