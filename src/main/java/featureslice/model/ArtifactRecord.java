package featureslice.model;

import java.util.List;
import java.util.Map;

/**
 * Provenance of one artifact.
 *
 * @param path         artifact path relative to its bundle directory
 * @param kind         how the artifact came to exist
 * @param sha256       content hash of the artifact
 * @param source       where the content came from: for {@link ArtifactKind#EXTRACTED}, the
 *                     original repository path; for resources, the classpath resource name
 * @param generator    the command or step that produced it (generated or recorded outputs)
 * @param inputs       artifacts or original files the generator consumed
 * @param attributes   additional facts (e.g. exit status, source commit)
 */
public record ArtifactRecord(
        String path,
        ArtifactKind kind,
        String sha256,
        String source,
        String generator,
        List<String> inputs,
        Map<String, String> attributes) {

    public ArtifactRecord {
        inputs = List.copyOf(inputs == null ? List.of() : inputs);
        attributes = Map.copyOf(attributes == null ? Map.of() : attributes);
    }
}
