package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonObject;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** One manifest and its root-relative files. The host supplies archive access and JSON decoding. */
public final class BedrockResourcePack<T> {
    private final PackFiles<T> files;
    private final PackManifestReader.Document manifest;
    private final PackManifest graph;
    private final Map<String, String> subpacks;

    private BedrockResourcePack(PackFiles<T> files, JsonObject json) {
        this.files = files;
        this.manifest = PackManifestReader.DOCUMENT.decode(json);
        this.graph = manifest.graph();
        this.subpacks = PackManifestReader.subpacks(json);
    }

    /** Prefer a root manifest, otherwise require exactly one wrapped manifest. */
    public static <T> BedrockResourcePack<T> open(PackFiles<T> files, Function<? super T, JsonObject> decoder) {
        String path = PackLayout.manifest(files);
        if (path == null) throw new IllegalStateException("Missing manifest.json");
        return new BedrockResourcePack<>(files.rootedAt(path.substring(0, path.lastIndexOf('/') + 1)), decoder.apply(files.get(path)));
    }

    public PackFiles<T> files() { return files; }
    public PackManifestReader.Document manifest() { return manifest; }
    public PackManifest graph() { return graph; }
    public PackManifest.Id id() { return graph.id(); }
    public List<PackManifest.Id> dependencies() { return graph.dependencies(); }
    public Map<String, String> subpacks() { return subpacks; }

    /** Use the base files for a stale selection from a server or saved world. */
    public PackView<T> selectOrBase(String folder) {
        return select(hasSubpack(folder) ? folder : "");
    }

    public boolean hasSubpack(String folder) {
        return folder.isEmpty() || subpacks.containsKey(folder);
    }

    /** Require an explicit choice by the caller when a server requests an unknown folder. */
    public PackView<T> select(String folder) {
        if (!hasSubpack(folder)) throw new IllegalArgumentException("Undeclared subpack: " + folder);
        return files.select(folder);
    }
}
