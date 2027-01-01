package featureslice.model;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Provenance manifest for one bundle of artifacts (a baseline run, an extracted subsystem, ...).
 * Written as {@code provenance.json} next to the artifacts it describes.
 */
public final class ProvenanceManifest {
    public static final String FILE_NAME = "provenance.json";

    private String purpose;
    private String createdAt;
    private String featuresliceVersion;
    private Map<String, String> environment = new LinkedHashMap<>();
    private List<SourceFileRecord> originalSources = new ArrayList<>();
    private List<ArtifactRecord> artifacts = new ArrayList<>();

    /** For Jackson. */
    public ProvenanceManifest() {}

    public ProvenanceManifest(String purpose, String featuresliceVersion) {
        this.purpose = purpose;
        this.featuresliceVersion = featuresliceVersion;
        this.createdAt = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString();
        environment.put("java.version", System.getProperty("java.version"));
        environment.put("os", System.getProperty("os.name") + " " + System.getProperty("os.version")
                + " " + System.getProperty("os.arch"));
    }

    public String getPurpose() { return purpose; }
    public String getCreatedAt() { return createdAt; }
    public String getFeaturesliceVersion() { return featuresliceVersion; }
    public Map<String, String> getEnvironment() { return environment; }
    public List<SourceFileRecord> getOriginalSources() { return originalSources; }
    public List<ArtifactRecord> getArtifacts() { return artifacts; }

    public void setPurpose(String purpose) { this.purpose = purpose; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }
    public void setFeaturesliceVersion(String v) { this.featuresliceVersion = v; }
    public void setEnvironment(Map<String, String> environment) { this.environment = new LinkedHashMap<>(environment); }
    public void setOriginalSources(List<SourceFileRecord> s) { this.originalSources = new ArrayList<>(s); }
    public void setArtifacts(List<ArtifactRecord> artifacts) { this.artifacts = new ArrayList<>(artifacts); }

    public ProvenanceManifest putEnvironment(String key, String value) {
        environment.put(key, value);
        return this;
    }

    public ProvenanceManifest addOriginalSource(SourceFileRecord record) {
        originalSources.add(record);
        return this;
    }

    public ProvenanceManifest addArtifact(ArtifactRecord record) {
        artifacts.add(record);
        return this;
    }

    public Path writeTo(Path bundleDir) throws IOException {
        Files.createDirectories(bundleDir);
        Path file = bundleDir.resolve(FILE_NAME);
        Json.mapper().writeValue(file.toFile(), this);
        return file;
    }

    public static ProvenanceManifest read(Path file) throws IOException {
        return Json.mapper().readValue(file.toFile(), ProvenanceManifest.class);
    }

    public static String sha256(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) {
                md.update(buf, 0, n);
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
