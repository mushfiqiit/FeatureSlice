package featureslice.indexing;

import featureslice.indexing.glean.GleanDb;

import java.nio.file.Path;
import java.util.Map;

/**
 * Outcome of indexing.
 *
 * @param db              Glean database ({@code <repository>/<commit>})
 * @param outputDir       bundle directory (facts, schema, summary, provenance)
 * @param filesIndexed    repository files recorded as {@code fsphp.File}
 * @param phpFilesParsed  PHP files parsed
 * @param parseErrorFiles PHP files with parse errors
 * @param factCounts      facts written per predicate
 * @param resolutionCounts references per resolution class
 */
public record IndexResult(GleanDb db, Path outputDir, int filesIndexed, int phpFilesParsed, int parseErrorFiles,
                          Map<String, Long> factCounts, Map<String, Long> resolutionCounts) {}
