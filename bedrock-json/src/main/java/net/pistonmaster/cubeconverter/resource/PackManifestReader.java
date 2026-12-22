package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.resource.PackManifest.Id;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

public final class PackManifestReader {
    private PackManifestReader() {}

    /** Script module dependencies belong to the script host, not the pack graph. */
    public static PackManifest read(JsonObject manifest) {
        var dependencies = new ArrayList<Id>();
        if (manifest.has("dependencies")) for (var entry : manifest.getAsJsonArray("dependencies")) {
            var dependency = entry.getAsJsonObject();
            if (!dependency.has("module_name")) dependencies.add(id(dependency));
        }
        return new PackManifest(id(manifest.getAsJsonObject("header")), dependencies);
    }

    /** Map folder_name to the display name in manifest order. Selection is up to the host. */
    public static Map<String, String> subpacks(JsonObject manifest) {
        var folders = new LinkedHashMap<String, String>();
        if (manifest.has("subpacks")) for (var entry : manifest.getAsJsonArray("subpacks")) {
            var subpack = entry.getAsJsonObject();
            String folder = subpack.get("folder_name").getAsString();
            String name = subpack.has("name") ? subpack.get("name").getAsString() : folder;
            folders.put(folder, name);
        }
        return Collections.unmodifiableMap(folders);
    }

    private static Id id(JsonObject object) {
        var uuid = UUID.fromString(object.get("uuid").getAsString());
        var value = object.get("version");
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString())
            return new Id(uuid, value.getAsString());
        var parts = value.getAsJsonArray();
        if (parts.size() != 3) throw new IllegalArgumentException("Expected three version numbers");
        return new Id(uuid, part(parts.get(0)) + "." + part(parts.get(1)) + "." + part(parts.get(2)));
    }

    private static int part(JsonElement value) {
        if (!value.getAsJsonPrimitive().isNumber()) throw new IllegalArgumentException("Invalid version");
        int number = value.getAsBigDecimal().intValueExact();
        if (number < 0) throw new IllegalArgumentException("Negative version");
        return number;
    }
}
