package featureslice.retrieval;

import featureslice.validation.ProcessResult;
import featureslice.validation.ProcessRunner;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * {@link SourceCodeReader} backed by Git objects ({@code git cat-file blob <commit>:<path>}), so it
 * returns the content of the indexed commit even if the working tree differs. Read only.
 */
public final class GitSourceCodeReader implements SourceCodeReader {
    private static final int CACHE_SIZE = 64;

    private final Path repository;
    private final String commit;
    private final Map<String, String> cache = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> e) {
            return size() > CACHE_SIZE;
        }
    };

    public GitSourceCodeReader(Path repository, String commit) {
        this.repository = repository.toAbsolutePath().normalize();
        this.commit = commit;
        if (!commit.matches("[0-9a-f]{40}")) {
            throw new IllegalArgumentException("Full commit hash required: " + commit);
        }
    }

    @Override
    public String commit() {
        return commit;
    }

    @Override
    public synchronized String read(String path) throws IOException {
        if (path.startsWith("/") || path.contains("..") || path.contains(":")) {
            throw new IllegalArgumentException("Bad repository path: " + path);
        }
        String cached = cache.get(path);
        if (cached != null) {
            return cached;
        }
        ProcessResult r = ProcessRunner.run(List.of("git", "-C", repository.toString(), "cat-file", "blob",
                commit + ":" + path), null);
        if (!r.succeeded()) {
            throw new IOException("No file " + path + " at " + commit + ": " + r.stderr().trim());
        }
        cache.put(path, r.stdout());
        return r.stdout();
    }

    @Override
    public List<String> lines(String path, int startLine, int endLine) throws IOException {
        String[] all = read(path).split("\n", -1);
        List<String> out = new ArrayList<>();
        for (int i = Math.max(1, startLine); i <= Math.min(endLine, all.length); i++) {
            String l = all[i - 1];
            out.add(l.endsWith("\r") ? l.substring(0, l.length() - 1) : l);
        }
        return out;
    }
}
