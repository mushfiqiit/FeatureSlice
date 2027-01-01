package featureslice.model;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProvenanceManifestTest {
    @Test
    void sha256MatchesKnownDigest(@TempDir Path dir) throws Exception {
        Path f = dir.resolve("abc.txt");
        Files.writeString(f, "abc");
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", ProvenanceManifest.sha256(f));
    }

    @Test
    void roundTripsThroughJson(@TempDir Path dir) throws Exception {
        ProvenanceManifest m = new ProvenanceManifest("test bundle", "0.1.0")
                .putEnvironment("php.version", "8.6.1")
                .addOriginalSource(new SourceFileRecord("https://example.invalid/r.git", "abc123", "lib/csv.php", "00"))
                .addArtifact(new ArtifactRecord("outputs/x.json", ArtifactKind.RECORDED_OUTPUT, "11",
                        "r@abc123", "php run_case.php", List.of("cases/x.json"), Map.of("exitCode", "0")));
        Path file = m.writeTo(dir);
        assertEquals(ProvenanceManifest.FILE_NAME, file.getFileName().toString());

        ProvenanceManifest back = ProvenanceManifest.read(file);
        assertEquals("test bundle", back.getPurpose());
        assertEquals("8.6.1", back.getEnvironment().get("php.version"));
        assertTrue(back.getEnvironment().containsKey("java.version"));
        assertEquals(m.getOriginalSources(), back.getOriginalSources());
        assertEquals(m.getArtifacts(), back.getArtifacts());
    }
}
