<?php
// php_ast_dump.php -- FeatureSlice parser adapter (NOT part of HotCRP).
//
// Parses PHP files with nikic/PHP-Parser and writes each file's AST as JSON.
// This script performs no name resolution, symbol extraction or fact
// construction: those happen in Java (featureslice.indexing.php). It only
// turns source text into a syntax tree.
//
// Usage: php php_ast_dump.php PHP_PARSER_ROOT SOURCE_ROOT FILE_LIST OUT_DIR
//   FILE_LIST: text file, one SOURCE_ROOT-relative path per line.
//   For the Nth listed file (0-based) writes OUT_DIR/N.json:
//     {"path": ..., "errors": [{"message", "startLine", "endLine"}], "ast": [...]}
//   and finally prints {"files": N, "withErrors": M, "parserVersion": ...} on stdout.

declare(strict_types=1);

if ($argc !== 5) {
    fwrite(STDERR, "Usage: php php_ast_dump.php PHP_PARSER_ROOT SOURCE_ROOT FILE_LIST OUT_DIR\n");
    exit(2);
}
[$_, $parserRoot, $sourceRoot, $fileList, $outDir] = $argv;

spl_autoload_register(function ($class) use ($parserRoot) {
    if (str_starts_with($class, "PhpParser\\")) {
        $f = "{$parserRoot}/lib/" . str_replace("\\", "/", $class) . ".php";
        if (is_file($f)) {
            require $f;
        }
    }
});

$parser = (new PhpParser\ParserFactory())->createForNewestSupportedVersion();

// Only line and byte positions are kept; comments (docblocks) and token
// positions are dropped to keep the AST small.
$stripComments = new class extends PhpParser\NodeVisitorAbstract {
    function enterNode(PhpParser\Node $node) {
        $a = $node->getAttributes();
        $node->setAttributes([
            "startLine" => $a["startLine"] ?? -1, "endLine" => $a["endLine"] ?? -1,
            "startFilePos" => $a["startFilePos"] ?? -1, "endFilePos" => $a["endFilePos"] ?? -1
        ]);
        return null;
    }
};
$traverser = new PhpParser\NodeTraverser();
$traverser->addVisitor($stripComments);

$paths = array_values(array_filter(array_map("rtrim", file($fileList)), fn($l) => $l !== ""));
$withErrors = 0;
foreach ($paths as $i => $path) {
    $code = file_get_contents("{$sourceRoot}/{$path}");
    $errors = new PhpParser\ErrorHandler\Collecting();
    $ast = $parser->parse($code, $errors) ?? [];
    $ast = $traverser->traverse($ast);
    $errs = [];
    foreach ($errors->getErrors() as $e) {
        $errs[] = ["message" => $e->getRawMessage(), "startLine" => $e->getStartLine(), "endLine" => $e->getEndLine()];
    }
    if ($errs) {
        ++$withErrors;
    }
    $json = json_encode(["path" => $path, "errors" => $errs, "ast" => $ast],
        JSON_UNESCAPED_SLASHES | JSON_UNESCAPED_UNICODE | JSON_INVALID_UTF8_SUBSTITUTE | JSON_PARTIAL_OUTPUT_ON_ERROR);
    file_put_contents("{$outDir}/{$i}.json", $json);
}
echo json_encode(["files" => count($paths), "withErrors" => $withErrors, "phpVersion" => PHP_VERSION]), "\n";
