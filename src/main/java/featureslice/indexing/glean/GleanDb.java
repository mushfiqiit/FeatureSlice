package featureslice.indexing.glean;

/**
 * A Glean database name. FeatureSlice uses {@code <repository>/<commit>} so every index is
 * identified by the commit it describes.
 */
public record GleanDb(String name, String instance) {
    public GleanDb {
        if (!name.matches("[A-Za-z0-9_.-]+") || !instance.matches("[A-Za-z0-9_.-]+")) {
            throw new IllegalArgumentException("Bad Glean database name: " + name + "/" + instance);
        }
    }

    public static GleanDb parse(String s) {
        int i = s.indexOf('/');
        if (i <= 0 || i == s.length() - 1) {
            throw new IllegalArgumentException("Expected NAME/INSTANCE: " + s);
        }
        return new GleanDb(s.substring(0, i), s.substring(i + 1));
    }

    @Override
    public String toString() {
        return name + "/" + instance;
    }
}
