package net.pistonmaster.cubeconverter.converter;

import net.pistonmaster.cubeconverter.model.element.ItemDisplayTransform;
import net.pistonmaster.cubeconverter.model.element.Bone;
import net.pistonmaster.cubeconverter.util.element.Vec2;

import java.util.List;
import java.util.Map;
import java.util.function.IntBinaryOperator;

/** Geometry consumed by the Java exporter, independent of the source parser. */
public interface ExportGeometry {
    List<Bone> bones();
    Vec2 textureSize();
    Map<String, ItemDisplayTransform> itemDisplayTransforms();
    Map<String, ? extends Sprite> textureMeshSprites();

    interface Sprite {
        int width();
        int height();
        IntBinaryOperator alpha();
    }
}
