# Vendored third-party code

## ANTLR PHP grammar (grammars-v4)

- Source: https://github.com/antlr/grammars-v4, directory `php/`
- Commit: c529ed0301e2a87cb6b7579187904544efdb69a8
- License: MIT (header of each grammar file)
- Vendored files and original sha256:
  - `PhpLexer.g4` → `src/main/antlr4/featureslice/indexing/php/antlr/PhpLexer.g4`
    (021434f3762d7f6a931f2f060dc9d57c6513eb009bb16b046db90673895c83ec), unmodified
  - `PhpParser.g4` → `src/main/antlr4/featureslice/indexing/php/antlr/PhpParser.g4`
    (8e52ff1b34efb771b50ad2fb695f75c71c0612aa35db656f6f112710f85fcef5), unmodified
  - `Java/PhpLexerBase.java` → `src/main/java/featureslice/indexing/php/antlr/PhpLexerBase.java`
    (dcfcbd24e147e7b4ad8b66f10386dbade930ba58cfb6c6c3b00ec3fdf171a301); one modification:
    the line `package featureslice.indexing.php.antlr;` was prepended.
- Use: only the `index parser-check --parser antlr` compatibility evaluator. It is not used for
  indexing, because it rejects 76 of 630 HotCRP files (see docs/implementation_status.md).

## nikic/PHP-Parser (not vendored)

- Source: https://github.com/nikic/PHP-Parser, tag v5.10.0, commit
  95d3450d7b8421795182fb4e310aa3c949423fa7, BSD-3-Clause.
- Cloned by `featureslice index setup` into `upstream/php-parser` (gitignored) and verified to be
  at that commit and unmodified before every parse. It is invoked as an external PHP process via
  `src/main/resources/featureslice/indexing/php/php_ast_dump.php`.
