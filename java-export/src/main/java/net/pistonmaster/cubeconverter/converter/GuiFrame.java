package net.pistonmaster.cubeconverter.converter;

import net.pistonmaster.cubeconverter.model.element.BoneTransforms;
import net.pistonmaster.cubeconverter.model.element.Cube;
import net.pistonmaster.cubeconverter.model.element.ItemDisplayTransform;
import net.pistonmaster.cubeconverter.util.element.Vec3;
import org.joml.Matrix4d;
import org.joml.Vector3d;

/** Project visible elements into one Java GUI frame, including when exported as separate parts. */
final class GuiFrame {
    private final Matrix4d view;
    private final Vector3d min = new Vector3d(Double.POSITIVE_INFINITY);
    private final Vector3d max = new Vector3d(Double.NEGATIVE_INFINITY);

    static GuiFrame forGeometry(ExportGeometry geometry) {
        var gui = geometry.itemDisplayTransforms().get("gui");
        return gui == null || Boolean.FALSE.equals(gui.fitToFrame()) ? null : new GuiFrame(gui);
    }

    private GuiFrame(ItemDisplayTransform gui) {
        var r = gui.rotation();
        var s = gui.scale();
        view = new Matrix4d().rotateXYZ(Math.toRadians(r.getX()), Math.toRadians(r.getY()), Math.toRadians(r.getZ()))
                .scale(s.getX(), s.getY(), s.getZ());
    }

    void include(Cube cube, Matrix4d bone) {
        var p = cube.getPivot();
        var matrix = new Matrix4d(view).mul(bone).translate(-p.getX(), p.getY(), p.getZ());
        BoneTransforms.rotateJava(matrix, cube.getRotation()).translate(p.getX(), -p.getY(), -p.getZ());
        var size = cube.getSize();
        var from = cube.getPosition().asJavaPosition(size).add(-8, 0, -8);
        var low = new Vector3d();
        var high = new Vector3d();
        matrix.transformAab(from.getX(), from.getY(), from.getZ(),
                from.getX() + size.getX(), from.getY() + size.getY(), from.getZ() + size.getZ(), low, high);
        min.min(low);
        max.max(high);
    }

    ItemDisplayTransform fit(ItemDisplayTransform gui, float modelScale) {
        double extent = Math.max(max.x - min.x, max.y - min.y);
        if (!(extent > 0) || !Double.isFinite(extent)) return gui;
        // Java scales around the center of the 16-unit square. Centering absorbs constant pivot offsets.
        var s = gui.scale();
        double largest = Math.max(Math.abs(s.getX()), Math.max(Math.abs(s.getY()), Math.abs(s.getZ())));
        double factor = Math.min(16 / (extent * modelScale), 4 / largest);
        var scale = new Vec3((float) (s.getX() * factor), (float) (s.getY() * factor), (float) (s.getZ() * factor));
        var center = min.add(max, new Vector3d()).mul(0.5 * modelScale);
        var origin = view.transformPosition(new Vector3d(0, 8, 0));
        var translation = new Vec3((float) ((origin.x - center.x) * factor),
                (float) ((origin.y - center.y) * factor), gui.translation().getZ());
        return new ItemDisplayTransform(gui.rotation(), translation, scale,
                Vec3.zero(), Vec3.zero());
    }
}
