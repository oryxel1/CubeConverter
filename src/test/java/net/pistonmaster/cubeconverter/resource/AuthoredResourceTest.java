package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.pistonmaster.cubeconverter.codec.CodecException;
import net.pistonmaster.cubeconverter.converter.BlockExporter;
import net.pistonmaster.cubeconverter.util.element.Direction;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AuthoredResourceTest {
    private static JsonObject json(String value) {
        return JsonParser.parseString(value).getAsJsonObject();
    }

    @Test void variantIndicesDoNotFlattenWeightedAlternatives() {
        var atlas = TextureAtlas.read(json("""
                {"texture_data":{"rock":{"textures":["smooth",{"variations":[
                  {"path":"rough","weight":3},{"path":"cracked","weight":1}]}]},
                  "plain":{"textures":{"path":"base"}}}}
                """));
        var rock = atlas.tiles().get("rock");
        assertEquals("rough", rock.path(1));
        assertEquals(3, rock.choices(1).get(0).weight());
        assertNull(rock.path(2));
        assertEquals("base", atlas.tiles().get("plain").path(2));
    }

    @Test void flipbookOrderMayRepeatButCannotReferenceMissingFrames() {
        var strip = Flipbook.read(json("""
                {"atlas_tile":"fire","flipbook_texture":"textures/fire","ticks_per_frame":3,
                 "blend_frames":false,"frames":[0,1,2,1]}
                """));
        assertTrue(strip.fits(16, 48));
        assertFalse(strip.fits(16, 32));
        assertEquals(List.of(0, 1, 2, 1), strip.frames());
        assertFalse(strip.blend());
        assertEquals("$.frames", assertThrows(CodecException.class, () -> Flipbook.read(json("""
                {"atlas_tile":"fire","flipbook_texture":"fire","frames":2.5}
                """))).diagnostic().path());
    }

    @Test void countedFramesEmitOnlyThePrefixWhileOmittedFramesUseTheWholeStrip() {
        var tile = json("""
                {"atlas_tile":"fire","flipbook_texture":"fire"}
                """);
        var order = new ArrayList<Integer>();
        Flipbook.read(tile).sequence().forEach(order::add);
        assertTrue(order.isEmpty());
        assertEquals(tile, Flipbook.CODEC.encode(Flipbook.read(tile)));
        tile.add("frames", JsonParser.parseString("[]"));
        assertEquals(tile, Flipbook.CODEC.encode(Flipbook.read(tile)));
        tile.addProperty("frames", "3");
        var counted = Flipbook.read(tile);
        counted.sequence().forEach(order::add);
        assertEquals(List.of(0, 1, 2), order);
        assertFalse(counted.fits(16, 32));
    }

    @Test void cullingMatchesTheSourceFaceIndependentlyOfNeighborDirection() {
        var culling = BlockCulling.read(json("""
                {"minecraft:block_culling_rules":{"description":{"identifier":"demo:box"},"rules":[
                  {"direction":"west","condition":"same_block","geometry_part":{"bone":"lid","cube":2,"face":"up"}},
                  {"direction":"south","geometry_part":{"bone":"lid"}}]}}
                """));
        var lid = new BlockExporter.Source("lid", 2, Map.of());
        assertEquals(List.of(Direction.WEST, Direction.SOUTH),
                culling.matching(lid, Direction.UP).stream().map(BlockCulling.Rule::direction).toList());
        assertEquals(1, culling.matching(lid, Direction.DOWN).size());
        assertTrue(culling.matching(new BlockExporter.Source("base", 2, Map.of()), Direction.UP).isEmpty());
    }

    @Test void weightedSoundDrawsUseHalfOpenIntervalsAndSkipSilentEntries() {
        var sound = SoundDefinition.read(json("""
                {"category":"block","sounds":[{"name":"a","weight":2},{"name":"b","weight":0},"c"]}
                """));
        assertEquals("a", sound.select(bound -> 1).name());
        assertEquals("c", sound.select(bound -> bound - 1).name());
        assertNull(SoundDefinition.read(json("{}")).select(bound -> fail()));
        assertThrows(IllegalArgumentException.class, () -> sound.select(bound -> bound));
    }
}
