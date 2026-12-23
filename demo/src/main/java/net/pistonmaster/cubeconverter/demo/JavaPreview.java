package net.pistonmaster.cubeconverter.demo;

import net.pistonmaster.cubeconverter.model.element.ItemDisplayTransform;
import net.pistonmaster.cubeconverter.model.element.Bone;
import net.pistonmaster.cubeconverter.model.impl.bedrock.BedrockGeometryModel;
import net.pistonmaster.cubeconverter.model.impl.java.JavaItemModel;
import net.pistonmaster.cubeconverter.util.element.Vec3;

import java.util.HashSet;

/** Keep the imported model intact so the reader can preserve face metadata and group ordering on export. */
final class JavaPreview {
    private JavaPreview() {}

    static BedrockGeometryModel geometry(String id, JavaItemModel item) {
        var result = new BedrockGeometryModel(id, item.textureSize());
        var names = new HashSet<String>();
        for (var group : item.bones()) {
            String name = group.getName();
            int suffix = 2;
            while (!names.add(name)) name = group.getName() + "." + suffix++;
            // Java groups are organizational. Element rotations already use model-space pivots.
            var pivot = group.getPivot().clone();
            pivot.setX(-pivot.getX());
            var bone = new Bone(name, pivot, Vec3.zero());
            result.bones().add(bone);
            group.getCubes().forEach((index, original) -> {
                var cube = original.clone();
                cube.setParent(bone.getName());
                cube.getPivot().setX(-cube.getPivot().getX());
                cube.getRotation().setX(-cube.getRotation().getX());
                cube.getRotation().setY(-cube.getRotation().getY());
                var uv = cube.getUvMap();
                uv.getUvMap().forEach((side, rect) -> {
                    if (rect == null) return;
                    String path = item.resolvedTexture(original, side);
                    if (path != null) uv.getMaterialInstances().put(side, path);
                });
                bone.getCubes().put(index, cube);
            });
        }
        item.display().entrySet().forEach(entry -> result.itemDisplayTransforms()
                .put(entry.getKey(), ItemDisplayTransform.parse(entry.getValue().getAsJsonObject())));
        return result;
    }
}
