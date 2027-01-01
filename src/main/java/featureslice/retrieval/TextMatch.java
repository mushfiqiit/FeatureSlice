package featureslice.retrieval;

import featureslice.indexing.php.FileCategory;

/** One line matching a text search (1-based line and column). */
public record TextMatch(String path, FileCategory category, int line, int column, String text) {}
