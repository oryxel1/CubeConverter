package org.cube.converter.converter;

import com.google.gson.JsonObject;
import org.cube.converter.model.element.BoneGeometry.TextureMesh;
import org.cube.converter.model.element.Cube;
import org.cube.converter.model.element.Parent;
import org.cube.converter.model.element.TextureMeshExtruder;
import org.cube.converter.util.element.Direction;
import org.cube.converter.util.element.Position3V;
import org.cube.converter.util.element.UVMap;

import java.util.List;

public final class TextureMeshExporter {
    private TextureMeshExporter() {}

    /** Expand one bone's texture meshes without mutating its authored cubes. */
    public static Iterable<Cube> cubes(Parent bone, ExportGeometry geometry, int limit) {
        Parent target = new Parent(bone.getName(), Position3V.zero(), Position3V.zero());
        append(target, bone.getGeometry().textureMeshes(), geometry, limit);
        return target.getCubes().values();
    }

    static void append(Parent parent, ExportGeometry geometry) {
        append(parent, parent.getGeometry().textureMeshes(), geometry, Integer.MAX_VALUE);
    }

    private static void append(Parent parent, List<TextureMesh> meshes, ExportGeometry geometry, int limit) {
        float width = geometry.getTextureSize().getX();
        float height = geometry.getTextureSize().getY();
        int index = parent.getCubes().size();
        for (TextureMesh mesh : meshes) {
            var sprite = geometry.getTextureMeshSprites().get(mesh.texture());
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

    private static int append(Parent parent, int index, TextureMesh mesh, Position3V position, Position3V size, UVMap map) {
        map.getUvMap().keySet().forEach(side -> map.getMaterialInstances().put(side, mesh.texture()));
        Cube cube = new Cube(mesh.position().clone(), position, size, mesh.rotation().clone(), false, map);
        cube.setParent(parent.getName());
        while (parent.getCubes().containsKey(index)) index++;
        parent.getCubes().put(index, cube);
        return index + 1;
    }
}
