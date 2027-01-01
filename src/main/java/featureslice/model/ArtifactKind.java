package featureslice.model;

/** How an artifact came to exist. */
public enum ArtifactKind {
    /** Verbatim copy of a file from an original checkout. */
    EXTRACTED,
    /** Written by FeatureSlice itself (harness, driver, test input shipped with FeatureSlice). */
    FEATURESLICE_RESOURCE,
    /** Produced by a FeatureSlice step (e.g. generated glue code). */
    GENERATED,
    /** Output recorded by executing code (e.g. a baseline produced by running the original feature). */
    RECORDED_OUTPUT
}
