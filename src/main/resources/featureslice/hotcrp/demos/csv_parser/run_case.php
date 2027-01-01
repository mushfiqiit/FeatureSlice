<?php
// run_case.php -- FeatureSlice demo driver (NOT part of HotCRP).
//
// Runs HotCRP's CsvParser on one input case and prints its observable
// behavior as JSON. CsvParser is loaded from HOTCRP_ROOT through HotCRP's own
// bootstrap (src/init.php) and autoloader (SiteLoader): no HotCRP code is
// copied or reimplemented here. Later milestones run this same driver against
// the extracted subsystem for differential testing.
//
// Usage: php run_case.php HOTCRP_ROOT CASE.json
//
// CASE.json fields:
//   content        (string, required) CSV text
//   type           ("comma"|"tab"|"bar"|"doublebar"|"guess", default "comma")
//   header         (bool, default false) read the first row as the header
//   comment_prefix (string|null, default null) skip lines with this prefix
//
// If FEATURESLICE_INCLUDES_OUT is set, the list of PHP files loaded during the
// run (get_included_files()) is written there as JSON at shutdown. This keeps
// stdout identical to the feature's observable behavior.

declare(strict_types=1);

if ($argc !== 3) {
    fwrite(STDERR, "Usage: php run_case.php HOTCRP_ROOT CASE.json\n");
    exit(2);
}
$root = rtrim(realpath($argv[1]) ?: "", "/");
if ($root === "" || !is_file("{$root}/src/init.php")) {
    fwrite(STDERR, "Not a HotCRP checkout: {$argv[1]}\n");
    exit(2);
}
$includes_out = getenv("FEATURESLICE_INCLUDES_OUT");
if ($includes_out !== false && $includes_out !== "") {
    register_shutdown_function(function () use ($includes_out) {
        file_put_contents($includes_out, json_encode(get_included_files(), JSON_PRETTY_PRINT | JSON_UNESCAPED_SLASHES) . "\n");
    });
}
$case = json_decode((string) file_get_contents($argv[2]), true, 512, JSON_THROW_ON_ERROR);

require_once("{$root}/src/init.php");

$types = [
    "comma" => CsvParser::TYPE_COMMA,
    "tab" => CsvParser::TYPE_TAB,
    "bar" => CsvParser::TYPE_BAR,
    "doublebar" => CsvParser::TYPE_DOUBLEBAR,
    "guess" => CsvParser::TYPE_GUESS
];
$type = $types[$case["type"] ?? "comma"];

$csv = new CsvParser($case["content"], $type);
if (($case["comment_prefix"] ?? null) !== null) {
    $csv->add_comment_prefix($case["comment_prefix"]);
}
$out = ["header" => null, "rows" => []];
if ($case["header"] ?? false) {
    $csv->set_header($csv->next_list());
    $out["header"] = $csv->header();
}
while (($row = $csv->next_row()) !== null) {
    $out["rows"][] = [
        "landmark" => $csv->landmark(),
        "list" => $row->as_list(),
        "map" => $out["header"] !== null ? $row->as_map() : null
    ];
}
echo json_encode($out, JSON_PRETTY_PRINT | JSON_UNESCAPED_SLASHES | JSON_UNESCAPED_UNICODE) . "\n";
