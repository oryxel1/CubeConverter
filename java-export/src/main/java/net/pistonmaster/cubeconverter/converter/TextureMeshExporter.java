package net.pistonmaster.cubeconverter.converter;

import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.model.element.BoneGeometry.TextureMesh;
import net.pistonmaster.cubeconverter.model.element.Cube;
import net.pistonmaster.cubeconverter.model.element.Bone;
import net.pistonmaster.cubeconverter.model.element.TextureMeshExtruder;
import net.pistonmaster.cubeconverter.util.element.Direction;
import net.pistonmaster.cubeconverter.util.element.Vec3;
import net.pistonmaster.cubeconverter.util.element.UVMap;

import java.util.List;

public final class TextureMeshExporter {
    private TextureMeshExporter() {}

    /** Expand one bone's texture meshes without mutating its authored cubes. */
    public static Iterable<Cube> cubes(Bone bone, ExportGeometry geometry, int limit) {
        Bone target = new Bone(bone.getName(), Vec3.zero(), Vec3.zero());
        append(target, bone.getGeometry().textureMeshes(), geometry, limit);
        return target.getCubes().values();
    }

    static void append(Bone parent, ExportGeometry geometry) {
        append(parent, parent.getGeometry().textureMeshes(), geometry, Integer.MAX_VALUE);
    }

    private static void append(Bone parent, List<TextureMesh> meshes, ExportGeometry geometry, int limit) {
        float width = geometry.textureSize().getX();
        float height = geometry.textureSize().getY();
        int index = parent.getCubes().size();
        for (TextureMesh mesh : meshes) {
            var sprite = geometry.textureMeshSprites().get(mesh.texture());
            if (sprite == null) {
                UVMap map = UVMap.fromPerfaceUV(new JsonObject());
                map.getUvMap().put(Direction.UP, new Float[]{width, 0F, 0F, height});
                map.getUvMap().put(Direction.DOWN, new Float[]{width, height, 0F, 0F});
                float depth = mesh.usePixelDepth() ? Math.max(width, height) / 16F : 1F;
                index = append(parent, index, mesh, mesh.position().subtract(mesh.localPivot()),
                        mesh.scale().multiply(width, depth, height), map);
                continue;
            }
            for (var voxel : TextureMeshExtruder.extrude(mesh, width, height, sprite.width(), sprite.height(),
                    sprite.alpha(), limit)) {
                UVMap map = UVMap.fromPerfaceUV(new JsonObject());
                for (Direction side : Direction.values())
                    map.getUvMap().put(side, new Float[]{voxel.u(), voxel.v(), voxel.u(), voxel.v()});
                index = append(parent, index, mesh, voxel.origin(), voxel.size(), map);
            }
        }
    }

    private static int append(Bone parent, int index, TextureMesh mesh, Vec3 position, Vec3 size, UVMap map) {
        map.getUvMap().keySet().forEach(side -> map.getMaterialInstances().put(side, mesh.texture()));
        Cube cube = new Cube(mesh.position().clone(), position, size, mesh.rotation().clone(), false, map);
        cube.setParent(parent.getName());
        while (parent.getCubes().containsKey(index)) index++;
        parent.getCubes().put(index, cube);
        return index + 1;
    }
}
