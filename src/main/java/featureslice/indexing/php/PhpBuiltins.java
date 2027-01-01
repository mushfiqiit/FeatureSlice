package featureslice.indexing.php;

import com.fasterxml.jackson.databind.JsonNode;
import featureslice.model.Json;
import featureslice.validation.PhpRuntime;
import featureslice.validation.ProcessResult;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Internal (built-in) symbols of a PHP runtime, obtained by reflection in that runtime. */
public final class PhpBuiltins {
    static final String SCRIPT = "featureslice/indexing/php/php_builtins.php";

    /** Members of one internal class. */
    public record ClassInfo(String name, Set<String> methods, Set<String> properties, Set<String> constants) {}

    private final String phpVersion;
    private final Set<String> functions;
    private final Set<String> constants;
    private final Map<String, ClassInfo> classes;

    public PhpBuiltins(String phpVersion, Set<String> functions, Set<String> constants, Map<String, ClassInfo> classes) {
        this.phpVersion = phpVersion;
        this.functions = Set.copyOf(functions);
        this.constants = Set.copyOf(constants);
        this.classes = Map.copyOf(classes);
    }

    /** Runs the bundled reflection script with {@code php}. */
    public static PhpBuiltins load(PhpRuntime php, Path workDir) throws IOException {
        Files.createDirectories(workDir);
        Path script = workDir.resolve("php_builtins.php");
        try (InputStream in = PhpBuiltins.class.getClassLoader().getResourceAsStream(SCRIPT)) {
            if (in == null) {
                throw new IOException("Missing resource " + SCRIPT);
            }
            Files.write(script, in.readAllBytes());
        }
        ProcessResult r = php.run(List.of(script.toString()), workDir);
        if (!r.succeeded()) {
            throw new IOException("php_builtins.php failed: " + r.stderr());
        }
        return parse(Json.mapper().readTree(r.stdout()));
    }

    public static PhpBuiltins parse(JsonNode j) {
        Set<String> fns = new HashSet<>();
        j.path("functions").forEach(f -> fns.add(f.asText().toLowerCase(Locale.ROOT)));
        Set<String> consts = new HashSet<>();
        j.path("constants").forEach(c -> consts.add(c.asText()));
        Map<String, ClassInfo> cls = new HashMap<>();
        j.path("classes").fields().forEachRemaining(e -> {
            JsonNode c = e.getValue();
            Set<String> m = new HashSet<>();
            c.path("methods").forEach(x -> m.add(x.asText().toLowerCase(Locale.ROOT)));
            Set<String> p = new HashSet<>();
            c.path("properties").forEach(x -> p.add(x.asText()));
            Set<String> k = new HashSet<>();
            c.path("constants").forEach(x -> k.add(x.asText()));
            cls.put(e.getKey(), new ClassInfo(c.path("name").asText(), m, p, k));
        });
        return new PhpBuiltins(j.path("phpVersion").asText(), fns, consts, cls);
    }

    public String phpVersion() {
        return phpVersion;
    }

    public boolean isFunction(String fqn) {
        return functions.contains(stripLeading(fqn).toLowerCase(Locale.ROOT));
    }

    public boolean isConstant(String fqn) {
        String n = stripLeading(fqn);
        // Namespaced constant names are case-insensitive in the namespace part.
        return constants.contains(n);
    }

    public ClassInfo clazz(String fqn) {
        return classes.get(stripLeading(fqn).toLowerCase(Locale.ROOT));
    }

    public boolean isClass(String fqn) {
        return clazz(fqn) != null;
    }

    /** Whether any internal class has a method / property / constant with this name. */
    public boolean anyClassHas(ReferenceKind kind, String member) {
        String lower = member.toLowerCase(Locale.ROOT);
        for (ClassInfo c : classes.values()) {
            if (has(c, kind, member, lower)) {
                return true;
            }
        }
        return false;
    }

    public static boolean has(ClassInfo c, ReferenceKind kind, String member, String lower) {
        return switch (kind) {
            case METHOD_CALL, STATIC_CALL -> c.methods().contains(lower);
            case PROPERTY_FETCH, STATIC_PROPERTY_FETCH -> c.properties().contains(member);
            case CLASS_CONSTANT_FETCH -> c.constants().contains(member);
            default -> false;
        };
    }

    private static String stripLeading(String s) {
        return s.startsWith("\\") ? s.substring(1) : s;
    }
}
