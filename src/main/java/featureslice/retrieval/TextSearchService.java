package featureslice.retrieval;

import java.io.IOException;
import java.util.List;

/**
 * Text search over every tracked file of the indexed commit: source, tests, configuration and
 * documentation. It supplements structured retrieval (Glean) with things structure does not capture,
 * such as names inside strings, JSON component definitions and prose.
 */
public interface TextSearchService {
    String commit();

    List<TextMatch> search(TextQuery query) throws IOException;
}
