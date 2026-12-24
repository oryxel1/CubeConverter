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
import com.google.gson.JsonPrimitive;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntUnaryOperator;

/** An item or terrain atlas. Indexed textures and weighted alternatives are separate dimensions. */
public record TextureAtlas(String name, Map<String, Tile> tiles, String resourcePackName,
                           Integer padding, Integer mipLevels) {
    public TextureAtlas(String name, Map<String, Tile> tiles) { this(name, tiles, null, null, null); }

    public TextureAtlas {
        tiles = Collections.unmodifiableMap(new LinkedHashMap<>(tiles));
    }

    /** Preserve authored spelling until the caller requests a normalized pack lookup. */
    public record TexturePath(String value) {
        public BedrockCodecs.ResourcePath resourcePath() { return new BedrockCodecs.ResourcePath(value); }
    }

    public record Variation(TexturePath texture, int weight) {
        public Variation(String path, int weight) { this(new TexturePath(path), weight); }
        public String path() { return texture.value(); }
        public BedrockCodecs.ResourcePath resourcePath() { return texture.resourcePath(); }
    }

    public record Group(List<Variation> choices) {
        public Group { choices = List.copyOf(choices); }
    }

    public sealed interface Textures {
        List<Group> groups();

        record Single(Group group) implements Textures {
            public List<Group> groups() { return List.of(group); }
        }

        record Indexed(List<Group> groups) implements Textures {
            public Indexed { groups = List.copyOf(groups); }
        }
    }

    public record Tile(Textures textures, Integer quad) {
        public Tile(Textures textures) { this(textures, null); }

        public boolean indexed() { return textures instanceof Textures.Indexed; }
        public List<List<Variation>> variants() { return textures.groups().stream().map(Group::choices).toList(); }

        static Tile overlay(Tile lower, Tile upper) {
            if (lower == null || !lower.indexed() || !upper.indexed()) return upper;
            var base = lower.textures.groups();
            var prefix = upper.textures.groups();
            if (prefix.size() >= base.size()) return upper;
            var groups = new ArrayList<>(prefix);
            groups.addAll(base.subList(prefix.size(), base.size()));
            return new Tile(new Textures.Indexed(groups), upper.quad);
        }

        public List<Variation> choices(int index) {
            if (index < 0) return List.of();
            if (textures instanceof Textures.Single single) return single.group.choices;
            var groups = textures.groups();
            return index < groups.size() ? groups.get(index).choices : List.of();
        }

        public Variation select(int index, IntUnaryOperator random) {
            return WeightedSelection.select(choices(index), Variation::weight, random);
        }

        /** Deterministic path for consumers that do not randomize texture variations. */
        public String path(int index) {
            var choices = choices(index);
            return choices.isEmpty() ? null : choices.get(0).path();
        }
    }

    private static final JsonDecoder<TexturePath> PATH = JsonCodecs.STRING.map(TexturePath::new)
            .when(value -> value instanceof JsonPrimitive text && text.isString(), in -> null);

    private static List<Variation> choice(TexturePath path, int weight) {
        return path == null || weight < 0 ? List.of() : List.of(new Variation(path, weight));
    }

    private static final JsonDecoder<List<Variation>> WEIGHTED = JsonDecoder.recordOf(
            PATH.optional("path"), BedrockCodecs.EXACT_INT.defaulted("weight", 1), TextureAtlas::choice);
    private static final JsonDecoder<List<Variation>> VARIATION = WEIGHTED
            .when(JsonObject.class::isInstance, PATH.map(path -> choice(path, 1)));
    private static final JsonDecoder<Group> GROUP = JsonDecoder.flatten(VARIATION).required("variations")
            .when(value -> value instanceof JsonObject object && object.get("variations") instanceof JsonArray, VARIATION)
            .map(Group::new);
    private static final JsonDecoder<Textures> TEXTURES = GROUP.list().<Textures>map(Textures.Indexed::new)
            .when(JsonArray.class::isInstance, GROUP.map(Textures.Single::new));
    private static final JsonDecoder<Tile> TILE = in -> new Tile(in.get("textures", TEXTURES),
            in.get("quad", JsonCodecs.INT, null));

    static final JsonDecoder<Tile> OPTIONAL_TILE = TILE.when(
            value -> value instanceof JsonObject tile && tile.has("textures"), in -> null);

    // Pack lookup only needs the atlas name and tiles. Layout metadata must not hide valid entries.
    static final JsonDecoder<TextureAtlas> PACK = in -> {
        var data = in.objectOrEmpty("texture_data");
        var tiles = TILE.recoveringMembers(key -> data.raw(key) instanceof JsonObject tile && tile.has("textures"));
        return new TextureAtlas(in.text("texture_name"), tiles.decode(data));
    };

    public static final JsonDecoder<TextureAtlas> DECODER = in -> {
        var data = in.objectOrEmpty("texture_data");
        return new TextureAtlas(in.text("texture_name"), TILE.members(key ->
                data.raw(key) instanceof JsonObject tile && tile.has("textures")).decode(data),
                in.text("resource_pack_name"), in.get("padding", JsonCodecs.INT, null),
                in.get("num_mip_levels", JsonCodecs.INT, null));
    };

    public static TextureAtlas read(JsonObject document) { return DECODER.decode(document); }

    public static Tile readTile(JsonObject entry) { return OPTIONAL_TILE.decode(entry); }
}
