package net.pistonmaster.cubeconverter.model.element;

import net.pistonmaster.cubeconverter.util.element.Vec3;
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
        var root = new Bone("root", Vec3.zero(), new Vec3(0, 0, 90));
        var child = new Bone("child", new Vec3(2, 0, 0), new Vec3(90, 0, 0));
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
        var locator = new BoneGeometry.Locator(new Vec3(3, 4, 0), new Vec3(0, 0, 90), true);
        var pivot = new Vec3(2, 2, 0);
        var attachment = BoneTransforms.resolve(pivot, locator, true);
        var pose = attachment.transform(new Matrix4f().scale(2, 3, 4));
        assertEquals(new Vector3f(2, -6, 0), pose.getTranslation(new Vector3f()));
        assertEquals(1, pose.m01(), 1e-6);
        assertEquals(0, BoneTransforms.resolve(pivot, locator, false).rotationZ());
        assertNull(attachment.transform(new Matrix4f().scale(0)));
    }

    @Test
    void combinesInflatedRestBoxesAcrossBonesWithoutIncludingTheOrigin() {
        var bone = new Bone("arm", Vec3.zero(), Vec3.zero());
        assertNull(GeometryBounds.cubes(List.of(bone)));
        var cube = new Cube(Vec3.zero(), new Vec3(3, 4, 5), new Vec3(1, 2, 3),
                Vec3.zero(), false, null);
        cube.setInflate(.5F);
        bone.getCubes().put(0, cube);
        var extra = GeometryBounds.box(new Vec3(4, 4, 5), new Vec3(1, 1, 1), new Vec3(1, 0, 0));
        assertEquals(new GeometryBounds(2.5F, 3.5F, 4.5F, 6, 6.5F, 8.5F),
                GeometryBounds.cubes(List.of(bone)).union(extra));
    }
}
