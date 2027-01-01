package featureslice.indexing.glean;

import java.io.IOException;

/** A glean command failed. */
public final class GleanException extends IOException {
    private static final long serialVersionUID = 1L;

    public GleanException(String message) {
        super(message);
    }
}
