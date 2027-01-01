package featureslice.validation;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class PhpRuntimeTest {
    @Test
    void missingExecutableIsReportedNotThrown() {
        PhpEnvironmentReport r = new PhpRuntime("/nonexistent/featureslice-php")
                .check("8.1.0", List.of("8.1"), List.of("json"));
        assertFalse(r.ok());
        assertNotNull(r.error());
        assertEquals(List.of("json"), r.missingExtensions());
    }

    @Test
    void explicitExecutableWins() {
        assertEquals("/opt/php", PhpRuntime.locate("/opt/php").executable());
    }
}
