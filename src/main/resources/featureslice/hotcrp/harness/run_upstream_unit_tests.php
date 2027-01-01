<?php
// run_upstream_unit_tests.php -- FeatureSlice harness (NOT part of HotCRP).
//
// Runs selected methods of HotCRP's own Unit_Tester (test/t_unit.php) against
// an unmodified HotCRP checkout, without going through test/run.php. run.php
// always connects to the MariaDB test database; the CSV unit tests use neither
// the database nor $this->conf, so they can be invoked directly.
//
// Usage: php run_upstream_unit_tests.php HOTCRP_ROOT METHOD_GLOB
// Output (stdout): JSON summary; exit status 0 iff every selected method passed.

declare(strict_types=1);

if ($argc !== 3) {
    fwrite(STDERR, "Usage: php run_upstream_unit_tests.php HOTCRP_ROOT METHOD_GLOB\n");
    exit(2);
}
$root = rtrim(realpath($argv[1]) ?: "", "/");
$glob = $argv[2];
if ($root === "" || !is_file("{$root}/test/setup.php")) {
    fwrite(STDERR, "Not a HotCRP checkout: {$argv[1]}\n");
    exit(2);
}

require_once("{$root}/test/setup.php");
require_once("{$root}/test/t_unit.php");

$rc = new ReflectionClass("Unit_Tester");
// The constructor only stores a Conf; the selected methods do not use it.
$tester = $rc->newInstanceWithoutConstructor();

$results = [];
foreach ($rc->getMethods(ReflectionMethod::IS_PUBLIC) as $m) {
    if (!str_starts_with($m->name, "test") || !fnmatch($glob, $m->name)) {
        continue;
    }
    $n0 = Xassert::$n;
    $s0 = Xassert::$nsuccess;
    $e0 = Xassert::$nerror;
    $exc = null;
    try {
        $m->invoke($tester);
    } catch (Throwable $t) {
        $exc = get_class($t) . ": " . $t->getMessage();
    }
    $n = Xassert::$n - $n0;
    $s = Xassert::$nsuccess - $s0;
    $e = Xassert::$nerror - $e0;
    $results[] = [
        "method" => $m->name,
        "assertions" => $n,
        "successes" => $s,
        "errors" => $e,
        "exception" => $exc,
        "ok" => $exc === null && $n === $s && $e === 0
    ];
}

$ok = !empty($results);
foreach ($results as $r) {
    $ok = $ok && $r["ok"];
}
echo json_encode([
    "hotcrpRoot" => $root,
    "glob" => $glob,
    "phpVersion" => PHP_VERSION,
    "methods" => $results,
    "assertions" => Xassert::$n,
    "successes" => Xassert::$nsuccess,
    "errors" => Xassert::$nerror,
    "ok" => $ok
], JSON_PRETTY_PRINT | JSON_UNESCAPED_SLASHES) . "\n";
exit($ok ? 0 : 1);
