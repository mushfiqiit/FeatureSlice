package featureslice.indexing.glean;

import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** Operations FeatureSlice needs from Glean. */
public interface GleanClient {
    /** Glean's identity (launcher description and help banner). */
    String version() throws IOException;

    /**
     * Creates a database from JSON fact files and finishes it.
     *
     * @param properties database properties (FeatureSlice records the repository and commit)
     */
    void create(GleanDb db, List<Path> factFiles, Map<String, String> properties) throws IOException;

    boolean exists(GleanDb db) throws IOException;

    /** {@code glean list} output as JSON. */
    JsonNode list() throws IOException;

    void delete(GleanDb db) throws IOException;

    /**
     * Runs an Angle query.
     *
     * @param limit  maximum number of results; {@code <= 0} means no limit
     * @param expand expand nested facts (e.g. a location's file path) instead of returning fact ids
     */
    QueryResult query(GleanDb db, String angle, int limit, boolean expand) throws IOException;
}
