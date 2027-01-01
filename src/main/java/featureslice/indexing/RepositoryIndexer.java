package featureslice.indexing;

import java.io.IOException;

/** Builds a structured index of a repository at one commit. */
public interface RepositoryIndexer {
    IndexResult index(IndexRequest request) throws IOException;
}
