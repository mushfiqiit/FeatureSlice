package featureslice.hotcrp;

import com.fasterxml.jackson.core.type.TypeReference;
import featureslice.model.Json;
import featureslice.model.TargetDescriptor;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;

/** Loads the HotCRP target descriptor bundled at {@code featureslice/hotcrp/target.json}. */
public final class HotcrpTarget {
    public static final String RESOURCE_ROOT = "featureslice/hotcrp/";

    private HotcrpTarget() {}

    public static TargetDescriptor descriptor() {
        return readResource("target.json", new TypeReference<>() {});
    }

    public static DemoDescriptor demo(String name) {
        if (!name.matches("[a-z0-9_]+")) {
            throw new IllegalArgumentException("Bad demo name: " + name);
        }
        return readResource("demos/" + name + "/demo.json", new TypeReference<>() {});
    }

    static <T> T readResource(String relative, TypeReference<T> type) {
        try (InputStream in = open(relative)) {
            return Json.mapper().readValue(in, type);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static InputStream open(String relative) throws IOException {
        InputStream in = HotcrpTarget.class.getClassLoader().getResourceAsStream(RESOURCE_ROOT + relative);
        if (in == null) {
            throw new IOException("Missing resource " + RESOURCE_ROOT + relative);
        }
        return in;
    }
}
