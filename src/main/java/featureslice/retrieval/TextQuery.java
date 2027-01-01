package featureslice.retrieval;

import featureslice.indexing.php.FileCategory;

import java.util.List;
import java.util.Set;

/**
 * A text search.
 *
 * @param pattern     POSIX extended regular expression, or a literal if {@code fixed}
 * @param fixed       treat the pattern as a literal string
 * @param ignoreCase  case-insensitive matching
 * @param wordRegexp  match whole words only
 * @param categories  restrict to these file categories (empty: all)
 * @param pathspecs   restrict to these git pathspecs (empty: whole repository)
 * @param maxResults  stop after this many matches (0: unlimited)
 */
public record TextQuery(String pattern, boolean fixed, boolean ignoreCase, boolean wordRegexp,
                        Set<FileCategory> categories, List<String> pathspecs, int maxResults) {
    public TextQuery {
        categories = Set.copyOf(categories);
        pathspecs = List.copyOf(pathspecs);
    }

    public static TextQuery literal(String text) {
        return new TextQuery(text, true, false, false, Set.of(), List.of(), 0);
    }

    public static TextQuery regex(String pattern) {
        return new TextQuery(pattern, false, false, false, Set.of(), List.of(), 0);
    }

    public TextQuery inCategories(Set<FileCategory> c) {
        return new TextQuery(pattern, fixed, ignoreCase, wordRegexp, c, pathspecs, maxResults);
    }

    public TextQuery limit(int n) {
        return new TextQuery(pattern, fixed, ignoreCase, wordRegexp, categories, pathspecs, n);
    }

    public TextQuery words() {
        return new TextQuery(pattern, fixed, ignoreCase, true, categories, pathspecs, maxResults);
    }
}
