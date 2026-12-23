package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** A localized classic skin catalog and the assets available under its manifest root. */
public final class ClassicSkinPack {
    private final PackFiles<byte[]> files;
    private final String root;
    private final String id;
    private final SkinPack catalog;
    private final JsonObject geometry;
    private final Set<String> models;

    public ClassicSkinPack(PackFiles<byte[]> files, String locale) throws IOException {
        this(files, locale, Integer.MAX_VALUE, Integer.MAX_VALUE);
    }

    public ClassicSkinPack(PackFiles<byte[]> files, String locale, int metadataLimit, int geometryLimit) throws IOException {
        this.files = files;
        root = SkinPack.root(files);
        var manifest = json("manifest.json", metadataLimit);
        if (!SkinPack.matches(manifest)) throw new IOException("The archive is not a Bedrock skin pack");
        id = manifest.get("header") instanceof JsonObject header && header.has("uuid")
                ? header.get("uuid").getAsString() : "";
        String path = "texts/" + locale + ".lang";
        Map<String, String> translations = files.contains(root + path)
                ? LanguageFile.parse(bytes(path, metadataLimit)).translations() : Map.of();
        catalog = SkinPack.read(json("skins.json", metadataLimit), translations);
        geometry = files.contains(root + "geometry.json") ? json("geometry.json", geometryLimit) : null;
        models = geometry == null ? Set.of() : GeometrySource.discover(geometry).stream()
                .map(GeometrySource::identifier).collect(Collectors.toUnmodifiableSet());
    }

    private byte[] bytes(String path, int limit) throws IOException {
        byte[] data = files.get(root + path);
        if (data == null || data.length > limit) throw new IOException("Missing or oversized " + path);
        return data;
    }

    private JsonObject json(String path, int limit) throws IOException {
        return PackJson.object(new String(bytes(path, limit), StandardCharsets.UTF_8));
    }

    public String id() { return id; }
    public SkinPack catalog() { return catalog; }
    public JsonObject geometry() { return geometry; }
    public boolean definesGeometry(String identifier) { return models.contains(identifier); }

    /** Return the actual pack path. Authorization to use a cape or skin remains with the host. */
    public String image(String name) {
        if (name == null || !name.endsWith(".png") || name.contains("\\") || name.contains(":")) return null;
        for (String part : name.split("/", -1)) {
            if (part.isEmpty() || part.equals(".") || part.equals("..")) return null;
        }
        return files.contains(root + name) ? root + name : null;
    }
}
