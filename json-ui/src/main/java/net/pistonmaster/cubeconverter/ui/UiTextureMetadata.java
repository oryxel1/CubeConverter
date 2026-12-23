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
package net.pistonmaster.cubeconverter.ui;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** Extracts the atlas fields consumed by the target native image metadata loader. */
public final class UiTextureMetadata {

    private UiTextureMetadata() {
    }

    /** Copy texture defaults into a resolved image control. Animated atlases take precedence. */
    public static void apply(JsonObject control, JsonObject texture) {
        if (texture.has("meta") && !texture.get("meta").isJsonNull()) {
            control.add("aseprite", animation(texture));
        } else {
            for (String name : new String[]{"nineslice_size", "base_size"}) {
                if (texture.has(name)) control.add(name, texture.get(name).deepCopy());
            }
        }
    }

    public static JsonObject animation(final JsonObject texture) {
        final JsonObject empty = metadata(0, 0, new JsonArray());
        try {
            final JsonObject meta = object(texture.get("meta"));
            final JsonElement image = meta.get("image");
            if (image == null || !image.isJsonPrimitive() || !image.getAsJsonPrimitive().isString()) {
                return empty;
            }
            final JsonObject size = object(meta.get("size"));
            final float width = number(size.get("w"));
            final float height = number(size.get("h"));
            final JsonArray frames = new JsonArray();
            final JsonElement sequence = texture.get("frames");
            if (sequence != null && !sequence.isJsonNull()) {
                if (!sequence.isJsonArray()) {
                    return empty;
                }
                for (final JsonElement value : sequence.getAsJsonArray()) {
                    final JsonObject frame = object(value);
                    final JsonObject origin = object(frame.get("frame"));
                    final int x = integer(origin.get("x"));
                    final int y = integer(origin.get("y"));
                    final int duration = integer(frame.get("duration"));
                    if (x < 0 || y < 0 || duration <= 0) {
                        return empty;
                    }
                    final JsonArray entry = new JsonArray();
                    entry.add(x);
                    entry.add(y);
                    entry.add(duration);
                    frames.add(entry);
                }
            }
            return metadata(width, height, frames);
        } catch (final IllegalArgumentException | IllegalStateException malformed) {
            // Native loading discards the whole sequence when one required frame field is invalid.
            return empty;
        }
    }

    private static JsonObject metadata(final float width, final float height, final JsonArray frames) {
        final JsonArray size = new JsonArray();
        size.add(width);
        size.add(height);
        final JsonObject result = new JsonObject();
        result.add("size", size);
        result.add("frames", frames);
        return result;
    }

    private static JsonObject object(final JsonElement value) {
        if (value == null || !value.isJsonObject()) {
            throw new IllegalArgumentException("Invalid native atlas object");
        }
        return value.getAsJsonObject();
    }

    private static float number(final JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException("Invalid native atlas number");
        }
        final float result = value.getAsFloat();
        if (!Float.isFinite(result)) {
            throw new IllegalArgumentException("Non-finite native atlas number");
        }
        return result;
    }

    private static int integer(final JsonElement value) {
        number(value);
        final double result = value.getAsDouble();
        if (result < Integer.MIN_VALUE || result > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Native atlas integer exceeds range");
        }
        return (int) result;
    }

}
