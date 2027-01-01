# HotCRP Investigation (Milestone 1)

Target: <https://github.com/kohler/hotcrp>, commit `c01f5fc17762b406f2e4f42c0f8cccafafa836c0`
(2026-12-24, "Contactdb deployments refuse to treat the contactdb as a normal conference"). This was
upstream `HEAD` when checked on 2026-12-31. It is also the commit of the local clone at
`~/Documents/hotcrp`, whose origin is a fork.

You can regenerate the figures below with `featureslice hotcrp inspect`.

## Repository structure

| Path | PHP files | Role |
|---|---|---|
| `*.php` (root) | 34 | Thin URL stubs (`paper.php`, `review.php`, …). `index.php` is the real web entry point. |
| `src/` | 401 | Domain code: `Conf` (`conference.php`), `Contact`, `PaperInfo`, `PaperSearch`, …, plus one-class-per-file subdirectories (`pages/p_*`, `api/api_*`, `search/st_*`, `settings/s_*`, `options/o_*`, `papercolumns/pc_*`, …). |
| `lib/` | 63 | Domain-independent utilities: `base.php`, `dbl.php` (DB layer), `csv.php`, `json.php`, `qrequest.php`, `navigation.php`, `mimetype.php`, … |
| `batch/` | 59 | CLI tools (`php batch/<name>.php`), each bootstrapping `Conf` itself. |
| `etc/` | 1 (+24 JSON) | Component ("Xt") definitions: `pages.json`, `apifunctions.json`, `searchkeywords.json`, `settinginfo.json`, …; `distoptions.php` is the options template. |
| `test/` | 69 | Test harness (`run.php`, `setup.php`), 63 `t_*.php` test classes, fixtures, `options.php`. |
| `conf/` | 0 | Empty in the repository. The site's `conf/options.php` is created at install time. |
| `scripts/`, `stylesheets/`, `images/` | — | Front-end assets served as-is (no build step). |

There is no Composer dependency tree. HotCRP needs only PHP and its extensions.

## Initialization

- `src/init.php` defines global constants (`REVIEW_*`, `CONFLICT_*`, `DTYPE_*`, `VIEWSCORE_*`,
  `NAME_*`, `TAG_*`) and then requires these files in order:
  `src/siteloader.php`, `lib/navigation.php`, `lib/polyfills.php`, `lib/base.php`,
  `lib/redirect.php`, `lib/dbl.php`, `src/helpers.php`, `src/conference.php`, `src/contact.php`.
  It then calls `Conf::set_current_time()`. Under the CLI SAPI it installs
  `BatchProcess::exception_handler`, which autoloads `lib/batchprocess.php`. It sets the C locale.
- **Requiring `src/init.php` does not read configuration or touch a database.** That happens only
  when `initialize_conf()` is called. `initialize_conf()` reads options, builds `new Conf($Opt, true)`,
  connects to MariaDB, and fails through `Multiconference::fail_bad_database` if it cannot.
- Web requests go through `index.php` → `Navigation` → `src/init.php` → `initialize_conf()` →
  `initialize_request()` → `handle_request()`. That last step dispatches page components from
  `etc/pages.json` to `src/pages/p_*.php`.

## Autoloading

`src/siteloader.php` defines `SiteLoader` and registers `SiteLoader::autoload` with
`spl_autoload_register`. It resolves a class name in this order:

1. It strips an optional `HotCRP\` namespace prefix.
2. It looks the class up in `SiteLoader::$map`, an explicit class → file table with 37 entries,
   for classes that do not live in a file named after them. For example, `CsvParser` and
   `CsvGenerator` both map to `lib/csv.php`.
3. Otherwise it uses `strtolower($class) . ".php"`. It resolves this through `expand_includes`,
   which maps class-name suffixes to directories and file prefixes using the 28-entry
   `SiteLoader::$suffix_map`. For example, `*_Page` maps to `src/pages/p_*.php`, `*_API` to
   `src/api/api_*.php`, and `*_Tester` to `test/t_*.php`. It then falls back to `src/` and `lib/`,
   plus any `$Opt["includePath"]`.

`SiteLoader::$root` is found by walking up from `src/` to the directory containing `src/init.php`.
An extracted subsystem that keeps HotCRP's relative layout can therefore reuse the original
autoloader unchanged.

## Configuration

- `$Opt` is a global array. The main options file is `conf/options.php`, or `HOTCRP_OPTIONS`, or an
  explicit path. Its template is `etc/distoptions.php`, which requires `dbName` and accepts
  `dbUser`, `dbPassword`, `dbHost`, `dsn`, and many site options. `$Opt["include"]` pulls in
  further option files. Multiconference installs go through `Multiconference::init`.
- Most runtime configuration lives in the database `Settings` table. A row named `opt.X` overrides
  `$Opt["X"]`.
- Tests use `test/options.php` (`dbName = hotcrp_testdb`, with a contact DB
  `hotcrp_testdb_cdb`), plus an optional `test/localoptions.php`.

## Database requirements

- MariaDB or MySQL, accessed through the `mysqli` extension (`lib/dbl.php`). The canonical schema
  is `src/schema.sql`, with 33 tables and schema version (`allowPaperOption`) 337. Migrations are
  in `src/updateschema.php`.
- Setup: `lib/createdb.sh [-c CONFIG] [MYSQLOPTIONS] [DBNAME]` creates the database and user, loads
  the schema, and writes `conf/options.php`. Tests need
  `lib/createdb.sh -c test/options.php` and
  `lib/createdb.sh -c test/cdb-options.php --no-dbuser`.
- **The CSV demo needs no database.** MariaDB is not installed on this machine yet (see
  unresolved issues).

## Existing tests

- Runner: `php test/run.php [--all] [-V] [Class[::method-glob]]`. Collections (`test01`…`test09`,
  `default`, `all`) are defined in `test/testinfo.json`, and the harness class `TestRunner` is in
  `test/setup.php`. Assertions use `xassert*` helpers that count into `Xassert::$n`, `$nsuccess`
  and `$nerror`.
- **`test/run.php` always calls `initialize_conf()` and connects to the test database,** even for
  pure unit tests. Attributes such as `#[RequireDb(false)]` only control whether the database is
  reset.
- CI (`.github/workflows/tests.yml`) runs `php test/run.php --all` on PHP 8.1–8.5 with MySQL,
  poppler-utils, and the `mbstring`, `intl` and `mysqlnd` extensions.
- `Unit_Tester` (`test/t_unit.php`) contains 33 `test_csv*` methods: 21 for `CsvParser` and
  12 for `CsvGenerator` table output. None of them uses `$this->conf` or the database.
  FeatureSlice runs them without a database through its own harness. The harness requires
  `test/setup.php` and `test/t_unit.php`, instantiates `Unit_Tester` without its constructor, and
  invokes the matching methods.

## Demonstration feature: CSV parsing (`CsvParser`)

- Location: `lib/csv.php`. It defines `CsvRow`, `CsvParserCommentPrefix`, `CsvParser` (about lines
  5–860), and `CsvGenerator` (lines 862 onward). HotCRP uses it for bulk assignment, user
  import, settings, and review uploads.
- Static dependency closure of `CsvRow`, `CsvParserCommentPrefix` and `CsvParser`, computed by
  tokenizing the code and filtering out PHP built-ins:
  - the only non-builtin function is `simplify_whitespace()`, from `lib/base.php`;
  - the non-builtin classes are only the three classes in `lib/csv.php` itself. `ArrayAccess`,
    `IteratorAggregate`, `Countable`, `JsonSerializable`, `Iterator` and `Exception` are built in.
  
  The file-level closure is therefore `{lib/csv.php, lib/base.php}`.
- `CsvGenerator` is excluded from the demo. It depends on `Conf`, `Filer`, `Navigation`,
  `Downloader`, `UnicodeHelper`, `is_usascii`, `mime_quote_string` and `debug_string_backtrace`,
  which is a much larger closure.
- When run through HotCRP's own bootstrap (`src/init.php`), the demo actually loads 12 original
  files. This comes from the runtime include trace:
  `lib/base.php`, `lib/batchprocess.php`, `lib/csv.php`, `lib/dbl.php`, `lib/navigation.php`,
  `lib/polyfills.php`, `lib/redirect.php`, `src/conference.php`, `src/contact.php`,
  `src/helpers.php`, `src/init.php`, `src/siteloader.php`.
  The gap between this list and the two-file static closure is what later dependency discovery
  and minimization must close.
