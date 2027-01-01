package featureslice.indexing.php;

import java.util.List;

/** Checks whether a parser accepts PHP source; used to evaluate parsers against a repository. */
public interface PhpSyntaxChecker {
    List<SyntaxError> check(String path, String content);

    String description();
}
