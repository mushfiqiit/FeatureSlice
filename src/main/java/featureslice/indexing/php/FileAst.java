package featureslice.indexing.php;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;

/**
 * The syntax tree of one file as produced by a {@link PhpAstParser}.
 *
 * @param path    repository-relative path
 * @param content the exact bytes that were parsed (PHP-Parser positions are byte offsets)
 * @param ast     list of top-level statement nodes in PHP-Parser's JSON form
 *                ({@code {"nodeType": "Stmt_Class", "attributes": {...}, ...}})
 * @param errors  parse errors (the tree then covers the recoverable part)
 */
public record FileAst(String path, byte[] content, JsonNode ast, List<SyntaxError> errors) {
    public FileAst {
        errors = List.copyOf(errors);
    }
}
