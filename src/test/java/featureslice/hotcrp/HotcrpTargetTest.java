package featureslice.hotcrp;

import featureslice.model.TargetDescriptor;
import org.junit.jupiter.api.Test;

import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HotcrpTargetTest {
    @Test
    void descriptorPinsAFullCommit() {
        TargetDescriptor t = HotcrpTarget.descriptor();
        assertEquals("hotcrp", t.name());
        assertTrue(t.commit().matches("[0-9a-f]{40}"), t.commit());
        assertEquals("src/init.php", t.bootstrap());
        assertTrue(t.demos().contains("csv_parser"));
    }

    @Test
    void csvDemoResourcesArePresent() throws Exception {
        DemoDescriptor d = HotcrpTarget.demo("csv_parser");
        assertEquals("CsvParser", d.primaryClass());
        assertFalse(d.cases().isEmpty());
        for (String c : d.cases()) {
            try (InputStream in = HotcrpTarget.open("demos/csv_parser/cases/" + c + ".json")) {
                assertTrue(in.readAllBytes().length > 0);
            }
        }
        try (InputStream in = HotcrpTarget.open("demos/csv_parser/" + d.driver())) {
            assertTrue(in.readAllBytes().length > 0);
        }
        try (InputStream in = HotcrpTarget.open(DemoRunner.UPSTREAM_TEST_HARNESS)) {
            assertTrue(in.readAllBytes().length > 0);
        }
    }

    @Test
    void rejectsPathLikeDemoNames() {
        assertThrows(IllegalArgumentException.class, () -> HotcrpTarget.demo("../target"));
    }
}
