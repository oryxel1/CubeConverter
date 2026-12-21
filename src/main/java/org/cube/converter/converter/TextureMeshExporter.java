package org.cube.converter.converter;

import com.google.gson.JsonObject;
import org.cube.converter.model.element.BoneGeometry.TextureMesh;
import org.cube.converter.model.element.Cube;
import org.cube.converter.model.element.Parent;
import org.cube.converter.model.impl.bedrock.BedrockGeometryModel;
import org.cube.converter.util.element.Direction;
import org.cube.converter.util.element.Position3V;
import org.cube.converter.util.element.UVMap;

final class TextureMeshExporter {
    static void append(Parent parent, BedrockGeometryModel geometry) {
        float width = geometry.getTextureSize().getX();
        float height = geometry.getTextureSize().getY();
        int index = parent.getCubes().size();
        for (TextureMesh mesh : parent.getGeometry().textureMeshes()) {
            var sprite = geometry.getTextureMeshSprites().get(mesh.texture());
            float dx = sprite == null ? width : width / sprite.width();
            float dz = sprite == null ? height : height / sprite.height();
            float pixel = sprite == null ? 1 : Math.max(dx, dz);
            float resolution = sprite == null ? Math.max(width, height) : Math.max(sprite.width(), sprite.height());
            float depth = pixel * (mesh.usePixelDepth() ? resolution / 16 : 1);
            Position3V size = mesh.scale().multiply(dx, depth, dz);
            Position3V origin = mesh.position().subtract(mesh.localPivot());
            int columns = sprite == null ? 1 : sprite.width();
            int rows = sprite == null ? 1 : sprite.height();
            for (int z = 0; z < rows; z++) {
                for (int x = 0; x < columns; x++) {
                    if (sprite != null && sprite.alpha().applyAsInt(x, z) < 2) continue;
                    UVMap map = UVMap.fromPerfaceUV(new JsonObject());
                    if (sprite == null) {
                        map.getUvMap().put(Direction.UP, new Float[]{width, 0F, 0F, height});
                        map.getUvMap().put(Direction.DOWN, new Float[]{width, height, 0F, 0F});
                    } else {
                        float u = (x + 0.5F) * dx;
                        float v = (z + 0.5F) * dz;
                        for (Direction side : Direction.values()) map.getUvMap().put(side, new Float[]{u, v, u, v});
                    }
                    map.getUvMap().keySet().forEach(side -> map.getMaterialInstances().put(side, mesh.texture()));
                    Position3V position = origin.add(x * size.getX(), 0, z * size.getZ());
                    Cube cube = new Cube(mesh.position().clone(), position, size.clone(), mesh.rotation().clone(), false, map);
                    cube.setParent(parent.getName());
                    while (parent.getCubes().containsKey(index)) index++;
                    parent.getCubes().put(index++, cube);
                }
            }
        }
    }
}
