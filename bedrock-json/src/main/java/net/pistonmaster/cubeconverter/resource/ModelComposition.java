package net.pistonmaster.cubeconverter.resource;

import net.pistonmaster.cubeconverter.model.element.ItemDisplayTransform;
import net.pistonmaster.cubeconverter.model.element.Bone;
import net.pistonmaster.cubeconverter.model.impl.bedrock.BedrockGeometryModel;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

/** Parts use the base model's coordinate space and texture atlas. */
public final class ModelComposition {
    private ModelComposition() {}

    public record Part(String geometry, String prefix, String parent) {}

    public static BedrockGeometryModel compose(ResourceLibrary library, String base, List<Part> parts) {
        var result = library.geometry(base).orElseThrow(() -> new IllegalArgumentException("Missing model " + base));
        for (var part : parts) {
            var model = library.geometry(part.geometry).orElseThrow(() -> new IllegalArgumentException("Missing model " + part.geometry));
            append(result, model, part.prefix, part.parent);
        }
        return result;
    }

    public static BedrockGeometryModel attach(BedrockGeometryModel base, BedrockGeometryModel part, String prefix, String parent) {
        var result = new BedrockGeometryModel(base.identifier(), base.textureSize().clone(), base.sourceVersion());
        base.bones().forEach(bone -> result.bones().add(bone.clone()));
        base.visibleBounds().entrySet().forEach(entry -> result.visibleBounds().add(entry.getKey(), entry.getValue().deepCopy()));
        base.itemDisplayTransforms().forEach((key, value) ->
                result.itemDisplayTransforms().put(key, ItemDisplayTransform.parse(value.toBedrock())));
        result.textureMeshSprites().putAll(base.textureMeshSprites());
        result.cape(base.cape());
        append(result, part, prefix, parent);
        return result;
    }

    private static void append(BedrockGeometryModel result, BedrockGeometryModel part, String prefix, String parent) {
        if (result.textureSize().getX() != part.textureSize().getX()
                || result.textureSize().getY() != part.textureSize().getY())
            throw new IllegalArgumentException("Mismatched texture atlases");
        var names = new HashSet<String>();
        for (var bone : result.bones())
            if (!names.add(bone.getName())) throw new IllegalArgumentException("Duplicate base bone");
        if (!parent.isEmpty() && !names.contains(parent)) throw new IllegalArgumentException("Missing attachment bone " + parent);
        var links = new HashMap<String, String>();
        for (var bone : part.bones()) {
            if (bone.getName().isEmpty() || !names.add(prefix + bone.getName()))
                throw new IllegalArgumentException("Invalid attachment bone " + bone.getName());
            links.put(bone.getName(), bone.getParent());
        }
        // Some vanilla files declare Head and refer to it as head. Prefer exact names
        // and accept a folded reference only if it identifies a single bone.
        var folded = new HashMap<String, String>();
        for (String name : links.keySet())
            folded.merge(name.toLowerCase(Locale.ROOT), name, (first, second) -> "");
        links.replaceAll((bone, reference) -> {
            if (reference.isEmpty() || links.containsKey(reference)) return reference;
            String resolved = folded.get(reference.toLowerCase(Locale.ROOT));
            if (resolved == null || resolved.isEmpty()) throw new IllegalArgumentException("Invalid parent " + reference);
            return resolved;
        });
        var done = new HashSet<String>();
        for (var bone : part.bones()) {
            String name = bone.getName();
            var chain = new HashSet<String>();
            while (!name.isEmpty() && !done.contains(name)) {
                if (!chain.add(name) || !links.containsKey(name)) throw new IllegalArgumentException("Invalid parent chain at " + name);
                name = links.get(name);
            }
            done.addAll(chain);
            var copy = new Bone(prefix + bone.getName(), bone.getPivot().clone(), bone.getRotation().clone());
            String target = links.get(bone.getName());
            copy.setParent(target.isEmpty() ? parent : prefix + target);
            copy.getGeometry().read(bone.getGeometry().toJson());
            bone.getCubes().forEach((key, cube) -> {
                var child = cube.clone();
                child.setParent(copy.getName());
                copy.getCubes().put(key, child);
            });
            result.bones().add(copy);
        }
        part.textureMeshSprites().forEach((key, sprite) -> {
            var old = result.textureMeshSprites().putIfAbsent(key, sprite);
            if (old != null && !old.equals(sprite)) throw new IllegalArgumentException("Conflicting sprite " + key);
        });
    }
}
