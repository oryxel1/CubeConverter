package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;

import java.util.ArrayList;
import java.util.List;

import static net.pistonmaster.cubeconverter.codec.JsonCodecs.INT;
import static net.pistonmaster.cubeconverter.codec.JsonCodecs.STRING;

/** Authored texture channels. Uniform values retain the on-disk channel order. */
public record TextureSet(Channel color, Channel normal, Channel heightmap, Channel metalnessEmissiveRoughness,
                         Channel metalnessEmissiveRoughnessSubsurface) {
    public sealed interface Channel permits Image, Uniform {}
    public record Image(String name) implements Channel {}
    public record Uniform(List<Integer> channels) implements Channel {
        public Uniform { channels = List.copyOf(channels); }
    }

    private static final JsonDecoder<Integer> BYTE = INT.range(0, 255);

    private static JsonDecoder<Channel> channel(int size) {
        return in -> {
            if (in.required() instanceof JsonPrimitive p && p.isString()) {
                String text = STRING.decode(in);
                if (!text.startsWith("#")) {
                    if (text.isEmpty()) throw in.expected("texture name");
                    return new Image(text);
                }
                if (size == 0 || text.length() != 1 + 2 * size || !text.substring(1).matches("[a-fA-F0-9]+"))
                    throw in.expected(size + " hexadecimal channels");
                var channels = new ArrayList<Integer>(size);
                for (int i = 1; i < text.length(); i += 2)
                    channels.add(Integer.parseInt(text.substring(i, i + 2), 16));
                return new Uniform(channels);
            }
            if (size == 0) throw in.expected("image name");
            if (size == 1 && in.value().isJsonPrimitive()) return new Uniform(List.of(BYTE.decode(in)));
            return new Uniform(BYTE.listOfSize(size).decode(in));
        };
    }

    public static final JsonDecoder<TextureSet> DECODER = root -> {
        JsonInput in = root.field("minecraft:texture_set");
        if (in.has("normal") && in.has("heightmap")) throw in.expected("either normal or heightmap");
        return new TextureSet(in.get("color", channel(4)), in.get("normal", channel(0), null),
                in.get("heightmap", channel(1), null), in.get("metalness_emissive_roughness", channel(3), null),
                in.get("metalness_emissive_roughness_subsurface", channel(4), null));
    };

    public static TextureSet read(JsonObject document) { return DECODER.decode(document); }

    /** Referenced images belong to the same pack and directory as the definition. */
    public record Resolved(TextureSet definition, PackResources.Layer layer, String path) {
        public Resolved {
            for (Channel channel : new Channel[]{definition.color, definition.normal, definition.heightmap,
                    definition.metalnessEmissiveRoughness, definition.metalnessEmissiveRoughnessSubsurface}) {
                if (channel instanceof Image image && layer.files().resolveTexture(imagePath(path, image)) == null)
                    throw new IllegalArgumentException("Missing local texture " + image.name());
            }
        }

        public PackResources.Texture texture(Image image) {
            String file = layer.files().resolveTexture(imagePath(image));
            return file == null ? null : new PackResources.Texture(layer, file);
        }

        public String imagePath(Image image) {
            return imagePath(path, image);
        }

        private static String imagePath(String path, Image image) {
            String name = image.name();
            String directory = path.substring(0, path.lastIndexOf('/') + 1);
            return name.startsWith("textures/") ? name : directory + name;
        }
    }
}
