package featureslice.validation;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Dotted numeric version (e.g. {@code 8.6.1}); suffixes such as {@code -dev} are ignored. */
public record VersionNumber(List<Integer> parts) implements Comparable<VersionNumber> {
    private static final Pattern LEADING = Pattern.compile("^\\s*(\\d+(?:\\.\\d+)*)");

    public VersionNumber {
        parts = List.copyOf(parts);
        if (parts.isEmpty()) {
            throw new IllegalArgumentException("empty version");
        }
    }

    public static VersionNumber parse(String text) {
        Matcher m = LEADING.matcher(text);
        if (!m.find()) {
            throw new IllegalArgumentException("Not a version number: " + text);
        }
        List<Integer> parts = new ArrayList<>();
        for (String s : m.group(1).split("\\.")) {
            parts.add(Integer.parseInt(s));
        }
        return new VersionNumber(parts);
    }

    /** {@code major.minor}, e.g. {@code 8.6}. */
    public String minor() {
        return parts.get(0) + "." + (parts.size() > 1 ? parts.get(1) : 0);
    }

    @Override
    public int compareTo(VersionNumber o) {
        for (int i = 0; i < Math.max(parts.size(), o.parts.size()); i++) {
            int a = i < parts.size() ? parts.get(i) : 0;
            int b = i < o.parts.size() ? o.parts.get(i) : 0;
            if (a != b) {
                return Integer.compare(a, b);
            }
        }
        return 0;
    }

    @Override
    public String toString() {
        return String.join(".", parts.stream().map(String::valueOf).toList());
    }
}
