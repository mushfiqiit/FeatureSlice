package featureslice.indexing.php;

import java.util.List;
import java.util.Locale;

/**
 * A declared symbol.
 *
 * @param qname     qualified name, e.g. {@code CsvParser::next_row}, {@code CsvParser::$header}
 * @param name      short name as written
 * @param kind      declaration kind
 * @param location  source range of the whole declaration
 * @param container enclosing class-like declaration for members, else null
 * @param modifiers e.g. {@code public}, {@code static}, {@code abstract}, {@code conditional}, {@code promoted}
 */
public record PhpDeclaration(String qname, String name, DeclarationKind kind, SourceLocation location,
                             PhpDeclaration container, List<String> modifiers) {
    public PhpDeclaration {
        modifiers = List.copyOf(modifiers);
    }

    public boolean isClassLike() {
        return kind == DeclarationKind.CLASS || kind == DeclarationKind.INTERFACE
                || kind == DeclarationKind.TRAIT || kind == DeclarationKind.ENUM;
    }

    /** Lookup key: PHP class, function and method names are case-insensitive; properties and constants are not. */
    public String key() {
        return switch (kind) {
            case PROPERTY, CONSTANT, CLASS_CONSTANT, ENUM_CASE ->
                    container == null ? qname : container.qname().toLowerCase(Locale.ROOT) + "::" + name;
            default -> qname.toLowerCase(Locale.ROOT);
        };
    }

    @Override
    public String toString() {
        return kind + " " + qname + " @" + location;
    }

    /** Identity is the object itself (two declarations can share a qname, e.g. conditional polyfills). */
    @Override
    public boolean equals(Object o) {
        return this == o;
    }

    @Override
    public int hashCode() {
        return System.identityHashCode(this);
    }
}
