/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package net.pistonmaster.cubeconverter.resource;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class PackResourcesTest {
    private final List<PackResources.Problem> problems = new ArrayList<>();

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    @SafeVarargs
    private final PackResources resources(PackFiles<byte[]>... packs) {
        var layers = new ArrayList<PackResources.Layer>();
        for (var pack : packs) layers.add(new PackResources.Layer("layer" + layers.size(), pack));
        return new PackResources(layers, "1.21.0", problems::add);
    }

    @Test
    void readsOnlyRequestedFamiliesAndKeepsLowerItemsAfterInvalidOverrides() {
        var base = PackFiles.of(Map.of("items/base.json", bytes("""
                {"minecraft:item":{"description":{"identifier":"apple"},"components":{"minecraft:icon":"fruit"}}}
                """)));
        var files = new LinkedHashMap<String, byte[]>();
        files.put("items/base.json", bytes("{"));
        files.put("subpacks/hd/textures/item_texture.json", bytes("""
                {"texture_data":{"fruit":{"textures":["normal","gold"]}}}
                """));
        var pack = resources(base, PackFiles.of(files).select("hd"));
        assertEquals("gold", pack.itemTextures().get("fruit").path(1));
        assertTrue(problems.isEmpty());
        assertEquals("fruit", pack.items().get("minecraft:apple").icon());
        assertEquals("normal", pack.itemIcon("apple", "unknown").orElseThrow().path(0));
        assertSame(pack.items(), pack.items());
        assertEquals(List.of("layer1/items/base.json"), problems.stream().map(p -> p.pack() + "/" + p.path()).toList());
    }

    @Test
    void selectsVersionsBeforeLayeringAliasesAndKeepsSnapshotsIndependent() {
        String actor = """
                {"minecraft:client_entity":{"description":{"identifier":"%s","min_engine_version":"%s","animations":{"%s":"%s"}}}}
                """;
        var pack = resources(PackFiles.of(Map.of(
                "entity/a.json", bytes(actor.formatted("pig", "1.20.0", "walk", "current")),
                "entity/future.json", bytes(actor.formatted("pig", "1.22.0", "walk", "future")),
                "entity/bad.json", bytes(actor.formatted("pig", "bad", "walk", "broken")))),
                PackFiles.of(Map.of("entity/a.json", bytes(actor.formatted("minecraft:pig", "1.8.0", "run", "fast")))));
        assertEquals(Map.of("walk", "current", "run", "fast"), pack.entities().get("minecraft:pig").resources().animations());
        pack.entityDescription("minecraft:pig").remove("animations");
        assertTrue(pack.entityDescription("minecraft:pig").has("animations"));
        assertEquals(List.of("entity/bad.json"), problems.stream().map(PackResources.Problem::path).toList());
    }

    @Test
    void resolvesParentsOutsideTheEntityDirectoryWithoutPublishingThemAsEntities() {
        var files = new LinkedHashMap<String, byte[]>();
        files.put("models/entity/child.json", bytes("""
                {"geometry.child:geometry.base":{}}
                """));
        files.put("models/base.json", bytes("""
                {"geometry.base":{"texturewidth":64}}
                """));
        var pack = resources(PackFiles.of(files));
        assertEquals(64F, pack.entityModels().get("geometry.child").textureSize().getX());
        assertFalse(pack.entityModels().containsKey("geometry.base"));
        assertTrue(pack.models().containsKey("geometry.base"));
        assertTrue(problems.isEmpty());
    }
}
