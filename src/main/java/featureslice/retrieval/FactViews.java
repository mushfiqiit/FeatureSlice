package featureslice.retrieval;

import com.fasterxml.jackson.databind.JsonNode;
import featureslice.indexing.php.DeclarationKind;
import featureslice.indexing.php.Resolution;

import java.util.Locale;

/**
 * Decodes facts as printed by {@code glean query --expand}. Tolerates both encodings glean uses
 * for nested values: a predicate reference is {@code {"id": N, "key": ...}} (expanded) or a bare
 * id; an enum is its name or its index.
 */
public final class FactViews {
    private FactViews() {}

    /** A declaration fact. */
    public record DeclarationView(long id, String qname, String name, String kind, String file, int startLine,
                                  int endLine, String container) {}

    /** A reference fact. */
    public record ReferenceView(long id, String kind, String name, String receiver, String file, int line,
                                int column, String resolution, String enclosing, int targetCount) {}

    /** The key of a fact, following one level of {@code {"id","key"}} wrapping. */
    public static JsonNode key(JsonNode fact) {
        return fact != null && fact.has("key") ? fact.get("key") : fact;
    }

    /** String key of a nested predicate reference such as {@code file}. */
    public static String stringKey(JsonNode n) {
        JsonNode k = key(n);
        return k == null || k.isMissingNode() || k.isNull() ? "" : (k.isTextual() ? k.asText() : k.toString());
    }

    /** {@code maybe} decoded: {@code {"just": x}} or the value itself. */
    public static JsonNode just(JsonNode n) {
        return n != null && n.has("just") ? n.get("just") : n;
    }

    public static String enumName(JsonNode n, Class<? extends Enum<?>> type) {
        if (n == null || n.isMissingNode() || n.isNull()) {
            return "";
        }
        if (n.isInt()) {
            Enum<?>[] vals = type.getEnumConstants();
            int i = n.asInt();
            return i >= 0 && i < vals.length ? gleanName(vals[i]) : Integer.toString(i);
        }
        if (n.isObject() && n.size() == 1) { // {"method": {}} form
            return n.fieldNames().next();
        }
        return n.asText();
    }

    /** Schema spelling of a Java enum constant: CLASS_CONSTANT → classConstant, CLASS → class_. */
    public static String gleanName(Enum<?> e) {
        String[] parts = e.name().toLowerCase(Locale.ROOT).split("_");
        StringBuilder b = new StringBuilder(parts[0]);
        for (int i = 1; i < parts.length; i++) {
            b.append(Character.toUpperCase(parts[i].charAt(0))).append(parts[i].substring(1));
        }
        String s = b.toString();
        return switch (s) {
            case "class", "interface", "trait", "enum", "function", "extends", "implements", "include",
                 "require", "static" -> s + "_";
            default -> s;
        };
    }

    public static DeclarationView declaration(JsonNode fact) {
        JsonNode k = key(fact);
        JsonNode loc = k.path("location");
        JsonNode cont = just(k.path("container"));
        return new DeclarationView(fact.path("id").asLong(-1), k.path("qname").asText(), k.path("name").asText(),
                enumName(k.path("kind"), DeclarationKind.class), stringKey(loc.path("file")),
                loc.path("startLine").asInt(), loc.path("endLine").asInt(),
                cont == null || cont.isMissingNode() ? "" : key(cont).path("qname").asText(""));
    }

    public static ReferenceView reference(JsonNode fact) {
        JsonNode k = key(fact);
        JsonNode loc = k.path("location");
        JsonNode enc = just(k.path("enclosing"));
        return new ReferenceView(fact.path("id").asLong(-1),
                enumName(k.path("kind"), featureslice.indexing.php.ReferenceKind.class), k.path("name").asText(),
                k.path("receiver").asText(), stringKey(loc.path("file")), loc.path("startLine").asInt(),
                loc.path("startColumn").asInt(), enumName(k.path("resolution"), Resolution.class),
                enc == null || enc.isMissingNode() ? "" : key(enc).path("qname").asText(""),
                k.path("targets").size());
    }
}
