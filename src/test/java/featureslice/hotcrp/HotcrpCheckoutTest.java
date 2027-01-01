package featureslice.hotcrp;

import featureslice.model.CheckoutStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Uses throwaway Git repositories; needs {@code git} on the PATH. */
class HotcrpCheckoutTest {
    @TempDir Path tmp;
    Path origin;
    String first;
    String second;

    @BeforeEach
    void makeOrigin() throws IOException {
        origin = tmp.resolve("origin");
        Files.createDirectories(origin);
        git(origin, "init", "--quiet");
        Files.writeString(origin.resolve("a.php"), "<?php\n");
        git(origin, "add", "a.php");
        git(origin, "-c", "user.name=t", "-c", "user.email=t@example.invalid", "commit", "--quiet", "-m", "one");
        first = HotcrpCheckout.git(origin, "rev-parse", "HEAD").trim();
        Files.writeString(origin.resolve("b.php"), "<?php\n");
        git(origin, "add", "b.php");
        git(origin, "-c", "user.name=t", "-c", "user.email=t@example.invalid", "commit", "--quiet", "-m", "two");
        second = HotcrpCheckout.git(origin, "rev-parse", "HEAD").trim();
    }

    @Test
    void missingCheckoutIsReported() throws IOException {
        CheckoutStatus st = new HotcrpCheckout(tmp.resolve("nope")).verify(first);
        assertFalse(st.exists());
        assertFalse(st.ok());
    }

    @Test
    void fetchClonesAtPinnedCommitAndVerifies() throws IOException {
        HotcrpCheckout co = new HotcrpCheckout(tmp.resolve("co"));
        assertEquals(HotcrpCheckout.FetchOutcome.CLONED, co.fetch(origin.toString(), first, false));
        assertTrue(co.verify(first).ok());
        assertFalse(co.verify(second).commitMatches());
        assertEquals(HotcrpCheckout.FetchOutcome.ALREADY_PINNED, co.fetch(origin.toString(), first, false));
    }

    @Test
    void modifiedUntrackedAndIgnoredFilesAllCountAsDirty() throws IOException {
        HotcrpCheckout co = new HotcrpCheckout(tmp.resolve("co"));
        co.fetch(origin.toString(), second, false);
        Files.writeString(co.root().resolve("a.php"), "<?php // changed\n");
        assertFalse(co.verify(second).pristine());
        git(co.root(), "checkout", "--quiet", "--", "a.php");
        assertTrue(co.verify(second).pristine());

        Files.writeString(co.root().resolve(".git/info/exclude"), "*.log\n");
        Files.writeString(co.root().resolve("x.log"), "generated");
        CheckoutStatus st = co.verify(second);
        assertFalse(st.pristine(), "ignored files must be detected too");
        assertTrue(st.dirtyEntries().stream().anyMatch(l -> l.contains("x.log")));
    }

    @Test
    void syncRequiresFlagAndPristineCheckout() throws IOException {
        HotcrpCheckout co = new HotcrpCheckout(tmp.resolve("co"));
        co.fetch(origin.toString(), first, false);
        assertThrows(IOException.class, () -> co.fetch(origin.toString(), second, false));

        Files.writeString(co.root().resolve("new.php"), "<?php\n");
        assertThrows(IOException.class, () -> co.fetch(origin.toString(), second, true));
        Files.delete(co.root().resolve("new.php"));

        assertEquals(HotcrpCheckout.FetchOutcome.SYNCED, co.fetch(origin.toString(), second, true));
        assertTrue(co.verify(second).ok());
    }

    private static void git(Path dir, String... args) throws IOException {
        HotcrpCheckout.git(dir, args);
    }
}
