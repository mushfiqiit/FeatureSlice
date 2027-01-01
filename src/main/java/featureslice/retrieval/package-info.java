/**
 * Retrieval over an indexed repository: structured queries against Glean
 * ({@link featureslice.retrieval.StructuredRetrieval}, Angle), text search over every tracked file
 * at the indexed commit ({@link featureslice.retrieval.TextSearchService}) as a supplement, and
 * exact source access ({@link featureslice.retrieval.SourceCodeReader}).
 */
package featureslice.retrieval;
