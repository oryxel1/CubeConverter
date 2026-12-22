package net.pistonmaster.cubeconverter.resource;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ResourceStackTest {
    private record Pack(PackManifest manifest, Map<String, String> files) implements ResourceStack.Pack<String> {}

    @Test
    void dependencyOrderOverridesInputOrderBeforeIndexingFiles() {
        var base = new PackManifest(new PackManifest.Id(new UUID(0, 1), "1"), List.of());
        var child = new PackManifest(new PackManifest.Id(new UUID(0, 2), "1"), List.of(base.id()));
        var files = ResourceStack.visible(List.of(new Pack(child, Map.of("a", "override")),
                new Pack(base, Map.of("a", "original", "b", "retained"))));
        assertEquals(List.of(new ResourceStack.File<>(base.id(), "b", "retained"),
                new ResourceStack.File<>(child.id(), "a", "override")), files);
    }
}
