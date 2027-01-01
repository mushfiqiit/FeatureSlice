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
3. **Docker is unusable here.** `docker info` panics (a daemon or client fault), so the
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
