package featureslice.retrieval;

import featureslice.indexing.RepositoryLayout;
import featureslice.indexing.php.FileCategory;
import featureslice.validation.ProcessResult;
import featureslice.validation.ProcessRunner;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * {@link TextSearchService} implemented with {@code git grep} against the indexed commit's tree
 * (not the working tree), so results always match the commit the Glean index describes.
 */
public final class GitGrepTextSearchService implements TextSearchService {
    private final Path repository;
    private final String commit;
    private final RepositoryLayout layout;

    public GitGrepTextSearchService(Path repository, String commit, RepositoryLayout layout) {
        if (!commit.matches("[0-9a-f]{40}")) {
            throw new IllegalArgumentException("Full commit hash required: " + commit);
        }
        this.repository = repository.toAbsolutePath().normalize();
        this.commit = commit;
        this.layout = layout;
    }

    @Override
    public String commit() {
        return commit;
    }

    @Override
    public List<TextMatch> search(TextQuery q) throws IOException {
        List<String> cmd = new ArrayList<>(List.of("git", "-C", repository.toString(), "grep", "-n", "--column",
                "-I", "--no-color", "--null"));
        cmd.add(q.fixed() ? "-F" : "-E");
        if (q.ignoreCase()) {
            cmd.add("-i");
        }
        if (q.wordRegexp()) {
            cmd.add("-w");
        }
        cmd.add("-e");
        cmd.add(q.pattern());
        cmd.add(commit);
        cmd.add("--");
        cmd.addAll(q.pathspecs());
        ProcessResult r = ProcessRunner.run(cmd, null);
        if (r.exitCode() == 1 && r.stderr().isBlank()) {
            return List.of(); // no matches
        }
        if (!r.succeeded()) {
            throw new IOException("git grep failed: " + r.stderr().trim());
        }
        List<TextMatch> out = new ArrayList<>();
        String prefix = commit + ":";
        for (String line : r.stdout().split("\n")) {
            // <commit>:<path>\0<line>\0<column>\0<text>
            String[] parts = line.split("\0", 4);
            if (parts.length < 4 || !parts[0].startsWith(prefix)) {
                continue;
            }
            String path = parts[0].substring(prefix.length());
            FileCategory cat = layout.category(path);
            if (!q.categories().isEmpty() && !q.categories().contains(cat)) {
                continue;
            }
            out.add(new TextMatch(path, cat, Integer.parseInt(parts[1]), Integer.parseInt(parts[2]), parts[3]));
            if (q.maxResults() > 0 && out.size() >= q.maxResults()) {
                break;
            }
        }
        return out;
    }
}
