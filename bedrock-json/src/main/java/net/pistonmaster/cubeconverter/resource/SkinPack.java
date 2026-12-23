/*
 * This file is part of ViaFabricPlus Bedrock - https://github.com/ViaVersionAddons/viafabricplus-bedrock
 * Copyright (C) 2021-2026 the original authors
 *                         - Florian Reuth <git@florianreuth.de>
 *                         - RK_01/RaphiMC
 * Copyright (C) 2023-2026 ViaVersion and contributors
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
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/** Classic skin metadata. File access and entitlement decisions belong to the host. */
public record SkinPack(String localizationName, String name, List<Skin> skins) {
    public record Skin(int index, String localizationName, String name, String texture, String geometry,
                       String cape, String type, JsonObject source) {
        public boolean standardGeometry() {
            return geometry.equals("geometry.humanoid.custom") || geometry.equals("geometry.humanoid.customSlim");
        }

        public boolean slim() {
            return geometry.endsWith("customSlim");
        }
    }

    public SkinPack {
        skins = List.copyOf(skins);
    }

    /** Require a single directory containing both the manifest and the skin catalog. */
    public static String root(PackFiles<?> files) {
        String found = null;
        for (String path : files.files()) {
            if (!path.equals("manifest.json") && !path.endsWith("/manifest.json")) continue;
            String root = path.substring(0, path.length() - "manifest.json".length());
            if (!files.contains(root + "skins.json")) continue;
            if (found != null) throw new IllegalArgumentException("Ambiguous skin pack");
            found = root;
        }
        if (found == null) throw new IllegalArgumentException("Missing skin pack manifest or skins.json");
        return found;
    }

    public static boolean matches(JsonObject manifest) {
        if (!(manifest.get("modules") instanceof JsonArray modules)) return false;
        for (var module : modules)
            if (module instanceof JsonObject value && "skin_pack".equals(JsonInput.root(value).get("type", TEXT, ""))) return true;
        return false;
    }

    private static final JsonDecoder<String> TEXT = JsonCodecs.TEXT.primitiveOrDefault("");
    private static final JsonDecoder<String> CAPE = TEXT.map(path -> path.getBytes(StandardCharsets.UTF_8).length >= 1024
            ? "" : path.substring(Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\')) + 1));

    public static JsonDecoder<SkinPack> decoder(Map<String, String> translations) {
        return JsonDecoder.object(in -> {
            String key = in.get("localization_name", TEXT, "");
            var skins = JsonCodecs.INPUT.indexedListWhere(JsonObject.class::isInstance, (index, skin) -> {
                String id = skin.get("localization_name", TEXT, "");
                String name = translate(translations, "skin." + key + "." + id, id);
                String texture = skin.get("texture", TEXT, "");
                return new Skin(index, id, name.isBlank() ? texture : name, texture, skin.get("geometry", TEXT, ""),
                        skin.get("cape", CAPE, ""), skin.get("type", TEXT, ""), skin.object());
            });
            return new SkinPack(key, translate(translations, "skinpack." + key, key), in.get("skins", skins));
        });
    }

    public static SkinPack read(JsonObject document, Map<String, String> translations) {
        return decoder(translations).decode(document);
    }

    private static String translate(Map<String, String> names, String key, String fallback) {
        return names.getOrDefault(LanguageFile.key(key), names.getOrDefault(key, fallback));
    }
}
