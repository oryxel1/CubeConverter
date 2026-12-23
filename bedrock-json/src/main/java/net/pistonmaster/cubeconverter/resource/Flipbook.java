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

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.JsonCodec;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.ObjectCodec;

import java.util.List;
import java.util.function.IntConsumer;

/** A vertical atlas animation. An omitted frame list uses the whole strip. */
public record Flipbook(String tile, int atlasIndex, int variant, String path, int ticks, boolean blend, Frames sequence) {
    public sealed interface Frames {
        /** Emit explicit metadata indices. An empty order leaves the strip in natural order. */
        void forEach(IntConsumer emit);
        boolean fits(int available);

        record All() implements Frames {
            public void forEach(IntConsumer emit) {}
            public boolean fits(int available) { return true; }
        }

        record Count(int count) implements Frames {
            public Count {
                if (count < 0) throw new IllegalArgumentException("Negative frame count");
            }
            public void forEach(IntConsumer emit) {
                for (int i = 0; i < count; i++) emit.accept(i);
            }
            public boolean fits(int available) { return count <= available; }
        }

        record Indices(List<Integer> indices) implements Frames {
            public Indices {
                indices = List.copyOf(indices);
                if (indices.stream().anyMatch(i -> i < 0)) throw new IllegalArgumentException("Negative frame");
            }
            public void forEach(IntConsumer emit) { indices.forEach(emit::accept); }
            public boolean fits(int available) { return indices.stream().allMatch(i -> i < available); }
        }
    }

    private static final JsonCodec<Integer> INTEGER = JsonCodec.of(JsonCodecs.INT::encode, BedrockCodecs.EXACT_INT);
    private static final JsonCodec<Integer> INDEX = INTEGER.validate(i -> i >= 0, "nonnegative index");
    private static final JsonCodec<String> NAME = JsonCodec.of(JsonCodecs.STRING::encode, JsonCodecs.TEXT)
            .validate(name -> !name.isBlank(), "nonblank name");
    private static final JsonCodec<Boolean> BLEND = JsonCodec.of(JsonCodecs.BOOLEAN::encode,
            in -> in.required().getAsBoolean());
    // All is represented by the absence of the field. Explicit zero and empty arrays retain their shape.
    private static final JsonCodec<Frames> FRAMES = JsonCodec.either(JsonArray.class::isInstance,
            Frames.Indices.class, INDEX.list().xmap(Frames.Indices::new, Frames.Indices::indices),
            Frames.Count.class, INDEX.xmap(Frames.Count::new, Frames.Count::count));
    public static final ObjectCodec<Flipbook> CODEC = JsonCodec.object(
            NAME.fieldOf("atlas_tile", Flipbook::tile),
            INDEX.fieldOf("atlas_index", Flipbook::atlasIndex).defaulted(0),
            INDEX.fieldOf("atlas_tile_variant", Flipbook::variant).defaulted(0),
            NAME.fieldOf("flipbook_texture", Flipbook::path),
            INTEGER.validate(i -> i > 0, "positive duration").fieldOf("ticks_per_frame", Flipbook::ticks).defaulted(1),
            BLEND.fieldOf("blend_frames", Flipbook::blend).defaulted(true),
            FRAMES.fieldOf("frames", Flipbook::sequence).defaulted(new Frames.All()), Flipbook::new);

    public Flipbook {
        if (tile.isBlank() || path.isBlank() || ticks <= 0 || atlasIndex < 0 || variant < 0 || sequence == null)
            throw new IllegalArgumentException("Invalid flipbook");
    }

    public static Flipbook read(JsonObject tile) { return CODEC.decode(tile); }
    public List<Integer> frames() { return sequence instanceof Frames.Indices list ? list.indices() : List.of(); }
    public int count() { return sequence instanceof Frames.Count count ? count.count() : 0; }

    public boolean fits(int width, int height) {
        return width > 0 && height > width && height % width == 0 && sequence.fits(height / width);
    }
}
