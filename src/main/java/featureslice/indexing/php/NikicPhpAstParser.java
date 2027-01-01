package featureslice.indexing.php;

import com.fasterxml.jackson.databind.JsonNode;
import featureslice.model.Json;
import featureslice.validation.PhpRuntime;
import featureslice.validation.ProcessResult;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * {@link PhpAstParser} that runs nikic/PHP-Parser under PHP through the bundled adapter script
 * {@code php_ast_dump.php}, which writes one JSON syntax tree per file.
 */
public final class NikicPhpAstParser implements PhpAstParser {
    static final String ADAPTER = "featureslice/indexing/php/php_ast_dump.php";

    private final PhpRuntime php;
    private final PhpParserTool tool;

    public NikicPhpAstParser(PhpRuntime php, PhpParserTool tool) {
        this.php = php;
        this.tool = tool;
    }

    @Override
    public String description() {
        return tool.description();
    }

    /** Writes the bundled adapter script into {@code dir} and returns its path. */
    public static Path materializeAdapter(Path dir) throws IOException {
        Files.createDirectories(dir);
        Path script = dir.resolve("php_ast_dump.php");
        try (InputStream in = NikicPhpAstParser.class.getClassLoader().getResourceAsStream(ADAPTER)) {
            if (in == null) {
                throw new IOException("Missing resource " + ADAPTER);
            }
            Files.write(script, in.readAllBytes());
        }
        return script;
    }

    @Override
    public ParseRun parse(Path sourceRoot, List<String> paths, Path workDir) throws IOException {
        tool.verify();
        Path root = sourceRoot.toAbsolutePath().normalize();
        Path work = workDir.toAbsolutePath().normalize();
        Path astDir = work.resolve("ast");
        Files.createDirectories(astDir);
        Path script = materializeAdapter(work);
        Path list = work.resolve("files.txt");
        Files.write(list, paths, StandardCharsets.UTF_8);
        ProcessResult r = php.run(List.of("-d", "memory_limit=2G", script.toString(), tool.root().toString(),
                root.toString(), list.toString(), astDir.toString()), work);
        if (!r.succeeded()) {
            throw new IOException("PHP-Parser adapter failed (exit " + r.exitCode() + "): " + r.stderr().trim());
        }
        return new ParseRun() {
            @Override
            public int size() {
                return paths.size();
            }

            @Override
            public FileAst read(int index) throws IOException {
                JsonNode doc = Json.mapper().readTree(astDir.resolve(index + ".json").toFile());
                String path = doc.path("path").asText();
                if (!path.equals(paths.get(index))) {
                    throw new IOException("AST " + index + " is for " + path + ", expected " + paths.get(index));
                }
                List<SyntaxError> errors = new ArrayList<>();
                for (JsonNode e : doc.path("errors")) {
                    errors.add(new SyntaxError(e.path("startLine").asInt(), 0, e.path("message").asText()));
                }
                byte[] content = Files.readAllBytes(root.resolve(path));
                return new FileAst(path, content, doc.path("ast"), errors);
            }
        };
    }
}
