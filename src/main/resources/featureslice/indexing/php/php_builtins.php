<?php
// php_builtins.php -- FeatureSlice adapter (NOT part of HotCRP).
// Prints the running PHP's internal symbols as JSON, so the Java resolver can
// classify references to PHP built-ins. Depends on the loaded extensions.

$classes = [];
foreach (array_merge(get_declared_classes(), get_declared_interfaces(), get_declared_traits()) as $c) {
    $rc = new ReflectionClass($c);
    if (!$rc->isInternal()) {
        continue;
    }
    $methods = array_map(fn($m) => strtolower($m->getName()), $rc->getMethods());
    $props = array_map(fn($p) => $p->getName(), $rc->getProperties());
    $classes[strtolower($c)] = [
        "name" => $c,
        "methods" => array_values(array_unique($methods)),
        "properties" => array_values(array_unique($props)),
        "constants" => array_keys($rc->getConstants())
    ];
}
echo json_encode([
    "phpVersion" => PHP_VERSION,
    "extensions" => get_loaded_extensions(),
    "functions" => get_defined_functions()["internal"],
    "constants" => array_keys(get_defined_constants()),
    "classes" => $classes
], JSON_UNESCAPED_SLASHES), "\n";
