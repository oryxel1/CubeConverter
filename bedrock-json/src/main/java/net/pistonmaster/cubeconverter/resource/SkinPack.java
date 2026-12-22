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

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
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

    public static boolean matches(JsonObject manifest) {
        if (!(manifest.get("modules") instanceof JsonArray modules)) return false;
        for (var module : modules)
            if (module instanceof JsonObject value && "skin_pack".equals(string(value, "type"))) return true;
        return false;
    }

    public static SkinPack read(JsonObject document, Map<String, String> translations) {
        String key = string(document, "localization_name");
        var skins = new ArrayList<Skin>();
        var entries = document.getAsJsonArray("skins");
        for (int i = 0; i < entries.size(); i++) {
            if (!(entries.get(i) instanceof JsonObject skin)) continue;
            String id = string(skin, "localization_name");
            String name = translate(translations, "skin." + key + "." + id, id);
            String texture = string(skin, "texture");
            String cape = string(skin, "cape");
            cape = cape.getBytes(StandardCharsets.UTF_8).length >= 1024 ? "" : cape.substring(Math.max(cape.lastIndexOf('/'), cape.lastIndexOf('\\')) + 1);
            skins.add(new Skin(i, id, name.isBlank() ? texture : name, texture, string(skin, "geometry"),
                    cape, string(skin, "type"), skin));
        }
        return new SkinPack(key, translate(translations, "skinpack." + key, key), skins);
    }

    private static String translate(Map<String, String> names, String key, String fallback) {
        return names.getOrDefault(LanguageFile.key(key), names.getOrDefault(key, fallback));
    }

    private static String string(JsonObject object, String key) {
        return object.has(key) && object.get(key).isJsonPrimitive() ? object.get(key).getAsString() : "";
    }
}
