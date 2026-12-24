package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PackManifestTest {
    @Test void serverOrderIsAuthoritativeEvenWhenABasePrecedesItsDependent() {
        var a = new PackManifest.Id(new UUID(0, 1), "1");
        var b = new PackManifest.Id(new UUID(0, 2), "1");
        var c = new PackManifest.Id(new UUID(0, 3), "1");
        var base = new PackManifest(a, List.of());
        var child = new PackManifest(b, List.of(a, a, b, new PackManifest.Id(c.uuid(), "2")));
        var unrelated = new PackManifest(c, List.of());
        assertEquals(List.of(base, child, unrelated),
                PackManifest.orderTopToBottom(List.of(base, child, unrelated), pack -> pack));
        assertEquals(List.of(unrelated, child),
                PackManifest.orderTopToBottom(List.of(unrelated, child), pack -> pack));
    }

    @Test void cyclicDependenciesDoNotDisplaceOtherServerPacks() {
        var a = new PackManifest.Id(new UUID(0, 1), "1");
        var b = new PackManifest.Id(new UUID(0, 2), "1");
        var stack = List.of(new PackManifest(a, List.of(b)),
                new PackManifest(new PackManifest.Id(new UUID(0, 3), "1"), List.of()),
                new PackManifest(b, List.of(a)));
        assertEquals(stack, PackManifest.orderTopToBottom(stack, pack -> pack));
    }

    @Test void ordersLongDependencyChainsWithoutARecursionLimit() {
        var packs = new ArrayList<PackManifest>();
        List<PackManifest.Id> dependencies = List.of();
        for (int i = 0; i < 512; i++) {
            var id = new PackManifest.Id(new UUID(0, i), "1.0.0");
            packs.add(0, new PackManifest(id, dependencies));
            dependencies = List.of(id);
        }
        var order = PackManifest.order(packs);
        assertEquals(512, order.size());
        assertEquals(packs.get(511).id(), order.get(0));
        assertEquals(packs.get(0).id(), order.get(511));
    }

    @Test void resolvesExactPackVersionsBeforeDependentsAndIgnoresScriptModules() {
        var child = PackManifestReader.read(JsonParser.parseString("""
                {"header":{"uuid":"00000000-0000-0000-0000-000000000002","version":[1,0,0]},
                "dependencies":[{"module_name":"@minecraft/server","version":"2.0.0"},
                {"uuid":"00000000-0000-0000-0000-000000000001","version":"1.0.0"}]}
                """).getAsJsonObject());
        var base = new PackManifest(new PackManifest.Id(new UUID(0, 1), "1.0.0"), List.of());
        assertEquals(List.of(base.id(), child.id()), PackManifest.order(List.of(child, base)));
        var wrong = new PackManifest(new PackManifest.Id(base.id().uuid(), "1.0.1"), List.of());
        assertEquals(List.of(base.id(), child.id(), wrong.id()), PackManifest.order(List.of(child, base, wrong)));
        assertThrows(IllegalArgumentException.class, () -> PackManifest.order(List.of(base, base)));
        assertThrows(IllegalArgumentException.class, () -> PackManifest.order(List.of(child, wrong)));
        var cycle = new PackManifest(base.id(), List.of(child.id()));
        assertThrows(IllegalArgumentException.class, () -> PackManifest.order(List.of(child, cycle)));
    }
}
