package local.platform;

import org.junit.jupiter.api.Test;

import java.util.List;

import static local.platform.PlatformData.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

class CatalogQueryTest {
    private final Service published = service("Repair", "Workflow", "Equipment Team", Mode.SHARED, Status.PUBLISHED);

    @Test
    void findsEachFieldIgnoringCaseAndSurroundingSpaces() {
        for (String search : List.of("  REPAIR ", "workFLOW", "Team")) {
            assertEquals(List.of(published), CatalogQuery.published(List.of(published), search, null));
        }
    }

    @Test
    void appliesModeAndVisibilityTogether() {
        Service draft = service("Repair", "Workflow", "Example", Mode.SHARED, Status.DRAFT);
        Service paused = service("Repair", "Workflow", "Example", Mode.SHARED, Status.PAUSED);
        Service otherMode = service("Repair", "Workflow", "Example", Mode.PRIVATE, Status.PUBLISHED);

        assertEquals(List.of(published), CatalogQuery.published(
                List.of(draft, paused, published, otherMode), "repair", Mode.SHARED));
    }

    @Test
    void blankQueryKeepsPublishedOrderAndModeFilter() {
        Service second = service("Archive", "Files", "Example", Mode.SHARED, Status.PUBLISHED);

        assertEquals(List.of(second, published), CatalogQuery.published(
                List.of(second, published), " \t ", Mode.SHARED));
        assertEquals(List.of(), CatalogQuery.published(List.of(published), null, Mode.SEMI_PRIVATE));
    }

    @Test
    void doesNotMatchAcrossFieldBoundaries() {
        assertEquals(List.of(), CatalogQuery.published(List.of(published), "pairwork", null));
    }

    private static Service service(String name, String description, String provider, Mode mode, Status status) {
        Template template = new Template(name, description, "日常运维", mode, "vendor-main",
                "协议", "说明", true, true, List.of());
        return new Service(name, "vendor", provider, template, status, "2026-12-22T00:00:00Z");
    }
}
