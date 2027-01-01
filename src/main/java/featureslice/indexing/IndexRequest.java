package featureslice.indexing;

import java.nio.file.Path;

/**
 * What to index.
 *
 * @param repositoryName short name used as the Glean database name (e.g. {@code hotcrp})
 * @param repositoryUrl  canonical repository URL (provenance)
 * @param checkout       verified original checkout (read only)
 * @param commit         commit the checkout must be at; becomes the Glean database instance
 * @param outputDir      where facts, schema copy, summary and provenance are written
 * @param replace        delete an existing database for this commit first
 */
public record IndexRequest(String repositoryName, String repositoryUrl, Path checkout, String commit,
                           Path outputDir, boolean replace) {}
