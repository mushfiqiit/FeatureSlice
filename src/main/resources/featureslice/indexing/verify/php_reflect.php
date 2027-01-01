<?php
// php_reflect.php -- FeatureSlice verification oracle (NOT part of HotCRP).
//
// Loads an unmodified HotCRP checkout through its own bootstrap and reports,
// via PHP reflection, the classes and functions declared in one file, with
// their members and line ranges. Used to check Glean facts against PHP itself.
//
// Usage: php php_reflect.php HOTCRP_ROOT RELATIVE_FILE CLASS...

declare(strict_types=1);
[$_, $root, $rel] = $argv;
$classes = array_slice($argv, 3);
$root = rtrim(realpath($root), "/");
require_once("{$root}/src/init.php");
$file = realpath("{$root}/{$rel}");
require_once($file);

$out = ["file" => $rel, "classes" => [], "functions" => []];
foreach ($classes as $c) {
    $rc = new ReflectionClass($c);
    if ($rc->getFileName() !== $file) {
        continue;
    }
    $methods = [];
    foreach ($rc->getMethods() as $m) {
        if ($m->getDeclaringClass()->getName() === $rc->getName() && $m->getFileName() === $file) {
            $methods[] = ["name" => $m->getName(), "startLine" => $m->getStartLine(), "endLine" => $m->getEndLine()];
        }
    }
    $props = [];
    foreach ($rc->getProperties() as $p) {
        if ($p->getDeclaringClass()->getName() === $rc->getName()) {
            $props[] = $p->getName();
        }
    }
    $consts = [];
    foreach ($rc->getReflectionConstants() as $k) {
        if ($k->getDeclaringClass()->getName() === $rc->getName()) {
            $consts[] = $k->getName();
        }
    }
    $out["classes"][] = ["name" => $rc->getName(), "startLine" => $rc->getStartLine(), "endLine" => $rc->getEndLine(),
        "parent" => $rc->getParentClass() ? $rc->getParentClass()->getName() : null,
        "interfaces" => $rc->getInterfaceNames(),
        "methods" => $methods, "properties" => $props, "constants" => $consts];
}
foreach (get_defined_functions()["user"] as $f) {
    $rf = new ReflectionFunction($f);
    if ($rf->getFileName() === $file) {
        $out["functions"][] = ["name" => $rf->getName(), "startLine" => $rf->getStartLine(), "endLine" => $rf->getEndLine()];
    }
}
echo json_encode($out, JSON_PRETTY_PRINT | JSON_UNESCAPED_SLASHES), "\n";
