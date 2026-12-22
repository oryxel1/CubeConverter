package org.cube.converter.converter;

import org.cube.converter.model.element.ItemDisplayTransform;
import org.cube.converter.model.element.Parent;
import org.cube.converter.util.element.Position2V;

import java.util.List;
import java.util.Map;
import java.util.function.IntBinaryOperator;

/** Geometry consumed by the Java exporter, independent of the source parser. */
public interface ExportGeometry {
    List<Parent> getParents();
    Position2V getTextureSize();
    Map<String, ItemDisplayTransform> getItemDisplayTransforms();
    Map<String, ? extends Sprite> getTextureMeshSprites();

    interface Sprite {
        int width();
        int height();
        IntBinaryOperator alpha();
    }
}
