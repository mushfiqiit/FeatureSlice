package featureslice.indexing.glean;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;

/**
 * Result of an Angle query.
 *
 * @param query   the Angle query text
 * @param facts   result facts as Glean prints them ({@code {"id": N, "key": ...}})
 * @param rawStderr glean's diagnostic output (statistics, warnings)
 */
public record QueryResult(String query, List<JsonNode> facts, String rawStderr) {
    public QueryResult {
        facts = List.copyOf(facts);
    }
}
