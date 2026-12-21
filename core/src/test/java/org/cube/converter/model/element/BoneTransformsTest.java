package org.cube.converter.model.element;

import org.cube.converter.util.element.Position3V;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.joml.Vector3f;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BoneTransformsTest {
    @Test
    void ancestorsRotateChildPivotsAndCyclesFail() {
        var root = new Parent("root", Position3V.zero(), new Position3V(0, 0, 90));
        var child = new Parent("child", new Position3V(2, 0, 0), new Position3V(90, 0, 0));
        child.setParent("root");
        var bones = Map.of("root", root, "child", child);
        var pivot = BoneTransforms.javaPose(child, bones).transformPosition(new Vector3d(-2, 0, 0));
        assertEquals(-2, pivot.y, 1e-6);
        root.setParent("child");
        assertThrows(IllegalArgumentException.class, () -> BoneTransforms.javaPose(child, bones));
    }

    @Test
    void entityRelativeKeepsTranslatedOriginButResetsTheBasis() {
        var pose = BoneTransforms.compose(new Matrix4f().scale(2), 1, 2, 3, 0, 0, 0, 1, 1, 1, true);
        assertEquals(new Vector3f(2, 4, 6), pose.getTranslation(new Vector3f()));
        assertEquals(new Vector3f(1), pose.getScale(new Vector3f()));
    }

    @Test
    void scaleFreeLocatorsKeepTheirTranslatedPosition() {
        var locator = new BoneGeometry.Locator(new Position3V(3, 4, 0), new Position3V(0, 0, 90), true);
        var pivot = new Position3V(2, 2, 0);
        var attachment = BoneTransforms.resolve(pivot, locator, true);
        var pose = attachment.transform(new Matrix4f().scale(2, 3, 4));
        assertEquals(new Vector3f(2, -6, 0), pose.getTranslation(new Vector3f()));
        assertEquals(1, pose.m01(), 1e-6);
        assertEquals(0, BoneTransforms.resolve(pivot, locator, false).rotationZ());
        assertNull(attachment.transform(new Matrix4f().scale(0)));
    }

    @Test
    void combinesInflatedRestBoxesAcrossBonesWithoutIncludingTheOrigin() {
        var bone = new Parent("arm", Position3V.zero(), Position3V.zero());
        assertNull(GeometryBounds.cubes(List.of(bone)));
        var cube = new Cube(Position3V.zero(), new Position3V(3, 4, 5), new Position3V(1, 2, 3),
                Position3V.zero(), false, null);
        cube.setInflate(.5F);
        bone.getCubes().put(0, cube);
        var extra = GeometryBounds.box(new Position3V(4, 4, 5), new Position3V(1, 1, 1), new Position3V(1, 0, 0));
        assertEquals(new GeometryBounds(2.5F, 3.5F, 4.5F, 6, 6.5F, 8.5F),
                GeometryBounds.cubes(List.of(bone)).union(extra));
    }
}
