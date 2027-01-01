package featureslice.validation;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VersionNumberTest {
    @Test
    void parsesAndComparesVersions() {
        assertEquals("8.6.1", VersionNumber.parse("8.6.1").toString());
        assertEquals("8.5", VersionNumber.parse("8.5.0-dev").minor());
        assertTrue(VersionNumber.parse("8.6.1").compareTo(VersionNumber.parse("8.1.0")) > 0);
        assertTrue(VersionNumber.parse("8.0.30").compareTo(VersionNumber.parse("8.1")) < 0);
        assertEquals(0, VersionNumber.parse("8.1").compareTo(VersionNumber.parse("8.1.0")));
    }

    @Test
    void rejectsNonVersions() {
        assertThrows(IllegalArgumentException.class, () -> VersionNumber.parse("php"));
    }
}
