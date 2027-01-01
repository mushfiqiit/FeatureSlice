# FeatureSlice — Implementation Status

Updated at the end of every milestone. The constraints are in
[project_specification.md](project_specification.md), and the target findings are in
[hotcrp_investigation.md](hotcrp_investigation.md).

## Milestone 1: Project setup, HotCRP environment, demonstration feature (2026-12-31)

### Completed work

- **Java project.** Java 21 and Maven, packaged as the executable fat JAR
  `target/featureslice-0.1.0-SNAPSHOT.jar` (maven-shade, `Main-Class: featureslice.cli.FeatureSliceCli`).
  It uses Picocli 4.7.6, Jackson 2.18.2 and JUnit 5.11.4. The enforcer requires JDK 21 or later.
  Surefire runs `*Test`, and failsafe runs `*IT` during `mvn verify`.
- **Package layout.** All the requested packages exist. Implemented in this milestone:
  - `cli`: commands `env`, `hotcrp fetch`, `hotcrp verify`, `hotcrp inspect`, `hotcrp demo`;
  - `model`: `TargetDescriptor`, `CheckoutStatus`, `ProvenanceManifest`, `ArtifactRecord`,
    `SourceFileRecord`, `Json`;
  - `validation`: `ProcessRunner`, `PhpRuntime`, `PhpEnvironmentReport`, `VersionNumber`;
  - `indexing`: `HotcrpInventoryScanner`, a static inventory;
  - `hotcrp`: `HotcrpTarget`, `HotcrpCheckout`, `DemoRunner`, `DemoDescriptor`, `DemoRunResult`.

  The packages `retrieval`, `specification`, `dependency`, `extraction`, `minimization` and `llm`
  contain only a `package-info.java` describing their planned role. Nothing in them is stubbed
  to look functional.
- **HotCRP obtained and pinned.** Commit `c01f5fc17762b406f2e4f42c0f8cccafafa836c0` is recorded in
  `src/main/resources/featureslice/hotcrp/target.json`. The checkout is at `upstream/hotcrp`
  (gitignored). It matches both upstream `HEAD` and the local clone `~/Documents/hotcrp` as of
  2026-12-31, so no sync was needed. `hotcrp fetch [--source URL|DIR] [--sync]` recreates or
  syncs it.
- **HotCRP investigation.** Structure, initialization, autoloading, configuration, database and
  tests are documented in `docs/hotcrp_investigation.md`.
- **PHP environment.** PHP 8.6.1 (Homebrew, `/opt/homebrew/bin/php`) with ctype, json, mbstring,
  intl, mysqli, mysqlnd and pcntl. `featureslice env` checks it against the descriptor.
- **Demonstration feature: `CsvParser`** (`lib/csv.php`). Its static file-level closure is
  `{lib/csv.php, lib/base.php}` (`simplify_whitespace`). It is exercised in two ways:
  1. HotCRP's own 33 `Unit_Tester::test_csv*` methods, through a database-free harness;
  2. seven input cases (comma, header map, quoting and multiline, tab, guessed pipe, comments and
     blank lines, Unicode), each run through a driver that loads `CsvParser` via HotCRP's own
     `src/init.php` and `SiteLoader`.

  `hotcrp demo csv_parser` records a baseline under `workspace/baselines/hotcrp/csv_parser/<UTC>/`.
  The baseline contains the driver and case inputs, the recorded outputs, the upstream test
  summary, per-case include traces, `summary.json` and `provenance.json`.

### Architectural decisions

1. **The original checkout is verified, never trusted.** `HotcrpCheckout.verify` requires
   `HEAD == pinned commit` and an empty `git status --porcelain --ignored --untracked-files=all`,
   so even generated, ignored files count as a modification. `DemoRunner` refuses to run unless
   the checkout passes, and it re-verifies afterwards.
2. **PHP drivers are bundled resources, not part of the target.** `run_case.php` and
   `run_upstream_unit_tests.php` live in `src/main/resources/featureslice/hotcrp/`. They are copied
   into each run directory with their own provenance (`FEATURESLICE_RESOURCE`). They take the
   HotCRP root as an argument, so the same driver can later target an extracted subsystem for
   differential testing.
3. **Upstream unit tests run without MariaDB.** `test/run.php` always connects to the database.
   The harness instead loads `test/setup.php` and `test/t_unit.php` and invokes the selected
   `Unit_Tester` methods directly, counting `Xassert` results.
4. **Expected outputs are recorded, not written.** Every output in a baseline comes from executing
   the original. The recorded outputs carry `RECORDED_OUTPUT` provenance: generator command,
   inputs, exit code, and the target repository and commit.
5. **Runtime include tracing.** With `FEATURESLICE_INCLUDES_OUT` set, the driver writes
   `get_included_files()` at shutdown. Stdout stays identical to the feature's behavior. The
   resulting traces seed the `originalSources` list in the provenance, with hashes, and will
   feed dependency discovery later.
6. **Provenance format.** Each bundle has one `provenance.json` (`ProvenanceManifest`) recording
   the purpose, creation time, FeatureSlice version, environment (Java, OS, PHP, target
   repository, commit and checkout), `originalSources[]` (repository, commit, path, sha256) and
   `artifacts[]` (path, kind, sha256, source, generator, inputs, attributes).
7. **Minimal extra packages.** Process execution and PHP discovery live in `featureslice.validation`,
   because running code under test is validation's job. No utility package was added beyond the
   requested set.

### Verification results

Commands were run with `JAVA_HOME=$(/usr/libexec/java_home -v 21)`.

- `mvn clean verify`: **BUILD SUCCESS, with no warnings.**
  - Unit tests (surefire): **20 run, 0 failures, 0 errors, 0 skipped.** They cover the CLI, the
    provenance round trip and SHA-256, version parsing, PHP-missing reporting, descriptor and
    resource presence, the inventory parsers, and checkout verification against throwaway Git
    repositories (clone at a pinned commit, mismatch, modified, untracked and ignored files, and
    the sync rules).
  - Integration tests (failsafe, `HotcrpEnvironmentIT`): **5 run, 0 failures, 0 skipped.** They
    check that PHP meets the requirements; that the checkout is pinned and pristine; that the
    inventory reflects HotCRP's structure; and that the demo command works with a relative
    workspace. They also run the CSV demo twice on the original and check that the upstream tests
    pass, all cases pass, the outputs are byte-identical across runs, the checkout is untouched,
    `lib/csv.php` and `lib/base.php` appear in the trace, and every artifact hash in the
    provenance matches.
- Executable JAR (`java -jar target/featureslice-0.1.0-SNAPSHOT.jar …`):
  - `env`: PHP 8.6.1 is at least 8.1.0 and has all required extensions. **OK.** Note that 8.6 is
    not in HotCRP's CI matrix.
  - `hotcrp fetch --source ~/Documents/hotcrp`: `ALREADY_PINNED`.
  - `hotcrp verify`: HEAD matches the pinned commit and the checkout is pristine. **OK.**
  - `hotcrp inspect`: 37 class-map entries, 28 suffix-map entries, 9 bootstrap includes,
    24 component files, 63 test classes, 33 schema tables.
  - `hotcrp demo csv_parser`: upstream tests **PASS (33 methods, 123/123 assertions)**. All
    **7/7 cases OK**, with no stderr output (no PHP 8.6 deprecations), and 12 original files
    executed. The checkout was pristine before and after. **Status OK.**
- A bug was found and fixed during verification: `hotcrp demo` failed with the default relative
  `--workspace`, because PHP runs with the run directory as its cwd. `DemoRunner` now makes the
  run directory absolute. The regression test is `HotcrpEnvironmentIT.demoCommandWorksWithRelativeWorkspace`.

### Unresolved issues

1. **PHP version outside HotCRP's CI matrix.** Homebrew installed PHP 8.6.1, but HotCRP CI covers
   8.1–8.5. Everything exercised so far runs without warnings. For closer fidelity, install
   `php@8.5` and select it with `--php` or `FEATURESLICE_PHP`.
2. **No MariaDB.** MariaDB/MySQL is not installed, so `php test/run.php` and any database-backed
   feature cannot run yet. The CSV demo does not need it. A database should be set up before a
   database-dependent feature is targeted.
3. **Docker is unusable here (resolved in milestone 2).** `docker info` panics (a daemon or client fault), so the
   environment is a native install, not a container. This matters for later reproducibility and
   sandboxing.
4. **Default JDK is 11.** `java` on the PATH is Temurin 11, and `mvn` and `java -jar` need
   `JAVA_HOME` pointing at JDK 21. The enforcer fails fast with a hint.
5. **Include traces over-approximate.** Bootstrapping through `src/init.php` pulls in 12 files,
   including `conference.php`, `contact.php` and `dbl.php`, where the static closure is 2.
   Reconciling these is deferred to the dependency-discovery and minimization milestones.
6. **The dependency analysis in the investigation was a one-off.** The static closure figure for
   `CsvParser` came from a tokenizer script outside the project, used during the investigation.
   Automated dependency discovery belongs to a later milestone.
7. **The integration tests need the checkout and PHP.** `mvn verify` fails without
   `upstream/hotcrp` or `php`. Use `-DskipITs` to run only the unit tests.

---

## Milestone 2: Repository indexing with Glean (2027-01-01)

### Completed work

- **Glean investigation.** Glean has no indexer for standard PHP; it indexes Hack, not PHP. The
  official demo image `ghcr.io/facebookincubator/glean/demo` no longer exists ("no such
  manifest"). Glean builds only on Linux. FeatureSlice therefore brings its own adapter: a
  custom `fsphp.1` schema, Java fact generation, and ingestion with `glean create`. Queries
  are written in Angle and run with `glean query`, both through `ProcessBuilder`
  (`GleanCliClient`). The Glean binary is reached through a `GleanLauncher`, which is either
  `native:PATH` or `docker[-amd64]:IMAGE`. The launcher is chosen with `--glean` or
  `$FEATURESLICE_GLEAN`. The candidate image is the community build
  `dgellow/glean@sha256:64fc28507d672a449480212cdfb8da8d717e4fea45ce4f00fc7b9a9a8050dd11`
  (amd64, built from upstream source), which has been pulled.
- **Parser evaluation.** Both candidate parsers were run on all 630 PHP files at the pinned
  commit (`featureslice index parser-check`):

  | Parser | Files with errors | Errors | Time |
  |---|---|---|---|
  | ANTLR grammars-v4 PHP grammar (vendored, Java) | 76 / 630 | 1,007 | 72–166 s |
  | nikic/PHP-Parser v5.10.0 (external PHP process) | 0 / 630 | 0 | 6–20 s |
  | `php -l` (reference) | 0 / 630 | 0 | – |

  The ANTLR grammar rejects common PHP 8 constructs used by HotCRP, such as `(expr)[...]`,
  `(expr)->m()`, `self::CONST[...]` and union-typed properties. **PHP-Parser is therefore the
  indexing parser.** It runs through `PhpAstParser` / `NikicPhpAstParser`, which uses the
  `php_ast_dump.php` adapter and emits JSON ASTs with byte offsets. All fact construction,
  name resolution and orchestration happen in Java. The ANTLR checker remains available for
  the compatibility evaluation. Provenance for both parsers is in
  `third_party/grammars-v4-php/PROVENANCE.md`.
- **Schema** (`src/main/resources/featureslice/indexing/glean/schema/fsphp.angle`):
  - index metadata: `IndexInfo` (repository, commit, indexer, parser, PHP version);
  - files: `File`, `FileInfo` (sha256, lines, category);
  - declarations: `Declaration`, covering classes, interfaces, traits, enums, functions,
    methods, properties, class constants, constants and enum cases, each with a precise
    location and container. Derived lookup predicates: `FileDeclaration`, `DeclarationName`,
    `Member`;
  - references: `Reference`, with kind, name, receiver, location, enclosing declaration,
    resolution and targets. Kinds are function, method and static calls, instantiations,
    class, constant and property references. Derived predicates: `ReferenceTarget`, `Call`,
    `Instantiation`;
  - inheritance: `Inheritance` and `InheritanceTarget`, covering extends, implements and
    trait use;
  - includes: `Include`, covering include and require with or without `_once`, with the target
    file when it can be evaluated statically.
- **Resolution classes.** Every reference, inheritance edge and include carries one of:
  - `resolved`: exactly one repository declaration;
  - `ambiguous`: several candidates. This covers unknown receivers, late-bound overrides, and a
    repository polyfill of a built-in;
  - `builtin`: a PHP built-in, from reflection on the running PHP;
  - `unresolved`: the name is static but nothing is declared in the repository or PHP. In
    practice this means external libraries, optional extensions, and absent config files;
  - `dynamic`: the name is computed at runtime, e.g. `$f()`, `new $c`, `$o->$m()`, a
    non-evaluable include path, or routing through `__call` or `__get`.

  Include paths are evaluated from literals, `__DIR__`, `__FILE__`, `dirname()`,
  concatenation, and HotCRP's `SiteLoader::resolve` and `SiteLoader::$root` (`HotcrpLayout`).
- **Pipeline.** `RepositoryIndexer` is implemented by `GleanPhpRepositoryIndexer`. It:
  1. checks that HEAD equals the pinned commit;
  2. lists the commit's files with `git ls-files`;
  3. parses, extracts and resolves;
  4. writes `facts.json`;
  5. runs `glean create --finish` with the properties `featureslice.commit`,
     `featureslice.repository` and `featureslice.indexer`;
  6. writes `summary.json` and `provenance.json`.

  The database is named `hotcrp/<commit>`, so each index is associated with its commit.
  Outputs go to `workspace/index/hotcrp/<commit>/`.
- **Retrieval:**
  - `GleanClient` / `GleanCliClient`;
  - `StructuredRetrieval`, with Angle query builders for declarations, members, callers,
    instantiations, subclasses, includes and references by resolution;
  - `TextSearchService` / `GitGrepTextSearchService`, which runs `git grep` over the pinned
    commit's tree, not the working tree, and filters by file category (source, test, config,
    documentation);
  - `SourceCodeReader` / `GitSourceCodeReader`, which uses `git cat-file` at the commit.
- **CLI.** `featureslice index` has these subcommands: `setup`, `parser-check`,
  `build [--facts-only] [--replace]`, `query ANGLE`, `search PATTERN`,
  `source PATH START END` and `verify [--report]`.
- **Verification harness.** `IndexVerifier` (`index verify`) runs Angle queries and compares
  the results with independent evidence:
  - PHP reflection of `lib/csv.php` and `lib/base.php` after loading `src/init.php`;
  - the source text at the reported locations;
  - `git grep` for callers of `simplify_whitespace`, for `new CsvParser`, and for subclasses
    of `PaperOption`;
  - the literal `require` statements in `src/init.php`;
  - the source of every reference marked dynamic.

### Architectural decisions

- Glean is the only store for structured facts. There is no in-memory graph substitute, and
  text search only supplements Glean.
- A custom Glean schema and fact generator were used, because Glean has no PHP indexer.
  Facts are written in Glean's JSON batch format, in dependency order, with enums as indices.
- The PHP AST comes from an external PHP process behind a Java interface (`PhpAstParser`).
  The other option, an ANTLR grammar inside the JVM, failed on HotCRP.
- Resolution is deliberately conservative. Uncertainty is recorded as `ambiguous` or
  `dynamic`, with all candidate targets, rather than guessed. Receiver types are inferred only
  from `$this`, `self`, `static`, `parent`, and from parameters, catch variables and locals
  with a single `new C` type that are never reassigned.

### Verification results

- `mvn clean verify` passes: **37 unit tests and 8 ITs (1 skipped)**, with no compiler
  warnings. The new unit tests cover:
  - the resolver: namespace fallback, built-ins, polyfill ambiguity, late binding, traits,
    `self` / `parent`, magic methods and unresolved classes;
  - the Glean batch writer: ordering, no forward fact references, `maybe` omission and enum
    encoding;
  - Glean CLI command construction and output parsing, using a stand-in executable;
  - the Docker launcher, database names, Angle escaping and `FactViews` decoding;
  - HotCRP file categories and comment stripping;
  - `git grep` and `git cat-file` against a temporary repository, confirming that results come
    from the commit and not from working-tree edits.
- `HotcrpIndexIT` indexes the real checkout. It checks that all 630 PHP files parse without
  errors, that every fact kind and resolution class is present, that the `CsvParser` and
  `CsvParser::next_row` locations match the source lines, and that the include facts for
  `src/init.php` match its literal `require` statements. Its Glean ingestion and Angle
  verification test is **skipped unless a Glean launcher is configured**.
- Fact generation on HotCRP c01f5fc takes about 25 s for 846 files, 630 of them PHP, with 0
  parse errors:

  | Facts | Count |
  |---|---|
  | Declaration | 20,143 |
  | Member | 18,980 |
  | Reference | 211,344 |
  | ReferenceTarget | 507,935 |
  | Call | 103,347 |
  | Instantiation | 4,712 |
  | Inheritance | 478 |
  | Include | 122 |

  | Resolution (references) | Count |
  |---|---|
  | resolved | 132,698 |
  | ambiguous | 54,767 |
  | builtin | 19,628 |
  | unresolved | 2,177 |
  | dynamic | 2,074 |

  Includes break down as 114 resolved, 6 dynamic and 2 unresolved. The 2 unresolved are
  `conf/serverid.php` (optional local config) and `test/oauth/vendor/autoload.php`, which are
  correctly absent from the repository.
- Manual comparisons with the source:
  - Reflection of `lib/csv.php` agrees on all 105 classes and methods, apart from 12 start lines.
    Those methods carry `#[\ReturnTypeWillChange]`, and PHP-Parser's range begins at the
    attribute; the verifier accepts this only when the lines in between are attributes or
    comments.
  - There are 41 `new CsvParser` sites.
  - The unresolved references are all genuinely external: Phan, the `ast` extension, the
    OAuth test vendor library, and `fastcgi_finish_request`.
- The HotCRP checkout stayed pristine throughout (`git status --porcelain --ignored` is empty).

### Unresolved issues

1. **Real Glean ingestion and Angle queries have NOT yet been executed.** Running the Glean
   Docker image was blocked by this session's tool-permission policy and needs explicit user
   approval. So the `glean create` batch format and the `glean query` output format (the
   parser accepts both an array and a stream of facts) are implemented according to the Glean
   documentation but are unverified against a real binary. This matters most for the remaining
   requirement, "verify real Glean integration". To complete it:
   `export FEATURESLICE_GLEAN=docker-amd64:dgellow/glean@sha256:64fc28507d672a449480212cdfb8da8d717e4fea45ce4f00fc7b9a9a8050dd11`,
   then run `featureslice index build --replace`, `featureslice index verify`, and
   `mvn verify`, which enables the Glean step of `HotcrpIndexIT`. The image is amd64-only, so
   on Apple silicon it runs under emulation and will be slow.
2. **Docker now works.** Milestone 1 issue 3 is resolved after restarting Docker Desktop
   (daemon 20.10.17).
3. **Types from docblocks are not inferred.** Receivers typed only in `@var` / `@param`
   comments, such as `$this->csvp->column`, resolve as `ambiguous` by name. This is the main
   source of the 54,767 ambiguous references.
4. **Built-ins come from PHP 8.6.** The built-in set is taken from the local PHP 8.6.1, which
   is outside HotCRP's 8.1–8.5 matrix. A few functions may be classified differently on older
   PHP versions.
5. **The IDE's compiler can corrupt Maven's output.** The VS Code Java extension (the Eclipse
   compiler) writes into `target/classes` and once left a class that threw "Unresolved
   compilation problems". Always use `mvn clean ...`.
6. **Extra checkout needed.** PHP-Parser is needed at `upstream/php-parser`
   (`featureslice index setup` clones it), so it is an additional external checkout for ITs.
