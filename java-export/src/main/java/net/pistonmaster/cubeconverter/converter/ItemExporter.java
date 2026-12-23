package net.pistonmaster.cubeconverter.converter;

import net.pistonmaster.cubeconverter.converter.ItemExportOptions.RotationFallback;
import net.pistonmaster.cubeconverter.converter.ItemExportResult.Diagnostic;
import net.pistonmaster.cubeconverter.converter.ItemExportResult.Issue;
import net.pistonmaster.cubeconverter.geometry.ModelFit;
import net.pistonmaster.cubeconverter.model.element.Bone;
import net.pistonmaster.cubeconverter.model.element.BoneHierarchy;
import net.pistonmaster.cubeconverter.model.element.BoneTransforms;
import net.pistonmaster.cubeconverter.model.element.Cube;
import net.pistonmaster.cubeconverter.model.impl.java.JavaItemModel;
import net.pistonmaster.cubeconverter.util.element.Direction;
import net.pistonmaster.cubeconverter.util.element.Vec3;
import net.pistonmaster.cubeconverter.util.math.Pair;
import net.pistonmaster.cubeconverter.util.math.matrix.MatrixUtil;
import org.joml.Matrix4d;
import org.joml.Vector3d;

import java.util.*;

public final class ItemExporter {
    private ItemExporter() {}

    private static final Matrix4d IDENTITY = new Matrix4d();
    public static List<JavaItemModel> exportItems(final String texture, final ExportGeometry geometry) {
        final List<JavaItemModel> models = new ArrayList<>();

        var frame = GuiFrame.forGeometry(geometry);
        var bones = new HashMap<String, Bone>();
        for (var bone : geometry.bones()) bones.putIfAbsent(bone.getName(), bone);
        final var hierarchy = new BoneHierarchy(bones);
        for (final Bone old : geometry.bones()) {
            final Bone parent = javaCopy(old, geometry);

            final List<Pair<Vec3, Vec3>> rotations = new ArrayList<>();
            for (var next : hierarchy.ancestorsInclusive(old)) {
                rotations.add(new Pair<>(next.getPivot(), next.getRotation()));
            }
            Collections.reverse(rotations);
            var pose = frame == null ? IDENTITY : BoneTransforms.javaPose(old, bones);

            PolygonExporter.append(parent, geometry.textureSize(), true);
            for (Map.Entry<Integer, Cube> entry : parent.getCubes().entrySet()) {
                final Cube cube = entry.getValue();

                if (cube.getUvMap().getUvMap().values().stream().noneMatch(Objects::nonNull)) {
                    continue;
                }
                cube.inflate();
                if (frame != null) frame.include(cube, pose);
                // Keep model-space positions when possible. For distant cubes,
                // move the center into the transform before applying rotations.
                final Vec3 position = cube.getPosition();
                final Vec3 size = cube.getSize();
                final Vec3 from = position.asJavaPosition(size);
                final Vec3 offset;
                float scale = 1;
                if (from.getJavaOverlap().isZero() && from.add(size).getJavaOverlap().isZero()) {
                    offset = Vec3.zero();
                } else {
                    final Vec3 half = size.multiply(0.5F, 0.5F, 0.5F);
                    offset = position.add(half);
                    // Centered elements have 24 horizontal units and 16 below Y=0.
                    scale = Math.max(1, Math.max(Math.abs(half.getY()) / 16,
                            Math.max(Math.abs(half.getX()), Math.abs(half.getZ())) / 24));
                    if (scale > 1) {
                        scale = Math.nextUp(scale);
                        size.scale(1 / scale);
                    }
                    position.set(-size.getX() / 2, -size.getY() / 2, -size.getZ() / 2);
                }
                final JavaItemModel model = JavaItemModel.withTexture(texture, geometry.textureSize());
                model.defaultTransformation(MatrixUtil.toTransform(rotations, cube, offset, scale));
                cube.getRotation().set(0, 0, 0);
                cube.getPivot().setX(-cube.getPivot().getX());

                final Bone newParent = new Bone(parent.getName(), Vec3.zero(), Vec3.zero());
                cube.setParent(newParent.getName());
                newParent.getCubes().put(1, cube);
                model.bones().add(newParent);

                models.add(model);
            }
        }

        for (var model : models) copyDisplay(geometry, model, frame, 1, null);
        return models;
    }

    public static JavaItemModel exportItem(String texture, final ExportGeometry geometry, final ItemExportOptions options) {
        final Map<Direction, String> map = new HashMap<>();

        for (Direction direction : Direction.values()) {
            map.put(direction, texture);
        }

        return exportItem(map, geometry, options);
    }

    public static JavaItemModel exportItem(final Map<Direction, String> textureMap, final ExportGeometry geometry, final ItemExportOptions options) {
        return exportItem(textureMap, geometry, options, ModelFit.JAVA_ITEM);
    }

    public static JavaItemModel exportItem(Map<Direction, String> textureMap, ExportGeometry geometry,
                                           ItemExportOptions options, ModelFit limits) {
        return export(textureMap, geometry, options, limits, null);
    }

    public static ItemExportResult exportWithDiagnostics(Map<Direction, String> textures, ExportGeometry geometry,
                                                         ItemExportOptions options, ModelFit limits) {
        var diagnostics = new ArrayList<Diagnostic>();
        var model = export(textures, geometry, options, limits, diagnostics);
        return new ItemExportResult(model, diagnostics);
    }

    private static JavaItemModel export(Map<Direction, String> textureMap, ExportGeometry geometry,
                                        ItemExportOptions options, ModelFit limits, List<Diagnostic> diagnostics) {
        Objects.requireNonNull(options);
        Objects.requireNonNull(limits);
        float scale = 1;
        var frame = GuiFrame.forGeometry(geometry);

        final Map<String, Bone> bones = new HashMap<>();
        for (final Bone bone : geometry.bones()) {
            bones.putIfAbsent(bone.getName(), bone);
        }

        final List<Bone> parents = new ArrayList<>();
        for (final Bone old : geometry.bones()) {
            final Bone parent = javaCopy(old, geometry);
            if (diagnostics != null && old.getParent() != null && !old.getParent().isEmpty()
                    && !bones.containsKey(old.getParent()))
                diagnostics.add(new Diagnostic(Issue.MISSING_PARENT, old.getName(), null));
            if (diagnostics != null && !old.getGeometry().neverRender()) {
                for (var mesh : old.getGeometry().textureMeshes()) {
                    if (!geometry.textureMeshSprites().containsKey(mesh.texture()))
                        diagnostics.add(new Diagnostic(Issue.MISSING_SPRITE, old.getName(), null));
                }
            }
            final Matrix4d pose = BoneTransforms.javaPose(old, bones);
            final boolean transformed = !pose.equals(IDENTITY);

            PolygonExporter.append(parent, geometry.textureSize(), false);
            for (Map.Entry<Integer, Cube> entry : parent.getCubes().entrySet()) {
                final Cube cube = entry.getValue();

                cube.inflate();
                if (frame != null && cube.getUvMap().getUvMap().values().stream().anyMatch(Objects::nonNull))
                    frame.include(cube, pose);
                if (transformed) {
                    applyBonePose(cube, pose);
                }
                cube.getPivot().setX(-cube.getPivot().getX());

                var target = options.target();
                if (target.singleAxis()) {
                    var angles = cube.getRotation();
                    float x = angles.getX(), y = angles.getY(), z = angles.getZ();
                    if (options.fallback() == RotationFallback.APPROXIMATE) RotationUtil.approximateRotation(cube);
                    convertToSingleAxis(cube);
                    angles.set(target.limit(angles.getX()), target.limit(angles.getY()), target.limit(angles.getZ()));
                    if (diagnostics != null && (x != -angles.getX() || y != -angles.getY() || z != angles.getZ()))
                        diagnostics.add(new Diagnostic(Issue.ROTATION_ADJUSTED, parent.getName(), entry.getKey()));
                } else {
                    cube.getRotation().setX(-cube.getRotation().getX());
                    cube.getRotation().setY(-cube.getRotation().getY());
                }

                if (cube.getUvMap().getUvMap().values().stream().anyMatch(Objects::nonNull)) {
                    if (diagnostics != null && cube.getUvMap().getUvMap().entrySet().stream()
                            .anyMatch(face -> face.getValue() != null && textureMap.get(face.getKey()) == null))
                        diagnostics.add(new Diagnostic(Issue.MISSING_TEXTURE, parent.getName(), entry.getKey()));
                    final Vec3 from = cube.getPosition();
                    var to = from.add(cube.getSize());
                    scale = Math.min(scale, Math.min(limits.fit(from.getX(), from.getY(), from.getZ()),
                            limits.fit(to.getX(), to.getY(), to.getZ())));
                }
            }

            parents.add(parent);
        }

        final JavaItemModel model = JavaItemModel.withTextures(textureMap, geometry.textureSize());
        model.bones().addAll(parents);

        // Position and size round independently before the client adds them.
        // Leave room for that last addition at the inclusive coordinate limit.
        final float factor = scale < 1 ? Math.nextDown(scale) : scale;
        if (!(factor > 0) || !Float.isFinite(1F / factor))
            throw new IllegalArgumentException("Unrepresentable model fitting scale");
        if (diagnostics != null && factor < 1) diagnostics.add(new Diagnostic(Issue.MODEL_SCALED, null, null));
        scale(model, factor);
        copyDisplay(geometry, model, frame, factor, diagnostics);
        return model;
    }

    private static void copyDisplay(ExportGeometry source, JavaItemModel target, GuiFrame frame, float scale,
                                    List<Diagnostic> diagnostics) {
        source.itemDisplayTransforms().forEach((context, transform) -> {
            switch (context) {
                case "gui" -> target.display().add(context, (frame == null ? transform : frame.fit(transform, scale)).toJava());
                case "firstperson_righthand", "firstperson_lefthand", "thirdperson_righthand", "thirdperson_lefthand",
                     "head", "ground", "fixed" -> target.display().add(context, transform.toJava());
                default -> {
                    if (diagnostics != null) diagnostics.add(new Diagnostic(Issue.UNSUPPORTED_DISPLAY_CONTEXT, null, null));
                }
            }
        });
    }

    private static Bone javaCopy(final Bone source, final ExportGeometry geometry) {
        final Bone copy = source.clone();
        if (source.getGeometry().neverRender()) copy.getCubes().clear();
        for (final Cube cube : copy.getCubes().values()) {
            cube.getUvMap().resizeBox(cube.getSize());
            if (cube.isMirror()) cube.getUvMap().mirrorForJava();
        }
        if (!source.getGeometry().neverRender()) TextureMeshExporter.append(copy, geometry);
        return copy;
    }

    private static void applyBonePose(final Cube cube, final Matrix4d pose) {
        // Move the pivot and unrotated box together. The element rotation then
        // applies the local cube rotation followed by all ancestor rotations.
        final Vec3 pivot = cube.getPivot();
        final Vector3d moved = pose.transformPosition(-pivot.getX(), pivot.getY(), pivot.getZ(), new Vector3d());
        final Vec3 target = new Vec3((float) -moved.x, (float) moved.y, (float) moved.z);
        cube.getPosition().set(cube.getPosition().add(target.subtract(pivot)));
        pivot.set(target);

        final Matrix4d rotation = BoneTransforms.rotateJava(new Matrix4d(pose), cube.getRotation());
        final double cosY = Math.hypot(rotation.m00(), rotation.m01());
        final double y = Math.atan2(-rotation.m02(), cosY);
        // At +/-90 degrees only the combined X/Z rotation is observable.
        final double x = cosY < 1E-10 ? 0 : Math.atan2(rotation.m12(), rotation.m22());
        final double z = cosY < 1E-10 ? Math.atan2(-rotation.m10(), rotation.m11()) : Math.atan2(rotation.m01(), rotation.m00());
        cube.getRotation().set((float) -Math.toDegrees(x), (float) -Math.toDegrees(y), (float) Math.toDegrees(z));
    }

    private static void scale(final JavaItemModel model, final float scale) {
        model.scale(1 / scale);

        for (final Bone parent : model.bones()) {
            for (Map.Entry<Integer, Cube> entry : parent.getCubes().entrySet()) {
                scale(entry.getValue(), scale);
            }
        }
    }

    private static void scale(final Cube cube, final float scale) {
        cube.getPosition().scale(scale);
        cube.getSize().scale(scale);
        cube.getPivot().scale(scale);
    }

    // Find the largest angle and use that one.
    private static void convertToSingleAxis(final Cube cube) {
        float largestAxis = 0;
        int axis = -1;
        final List<Float> axes = List.of(cube.getRotation().getX(), cube.getRotation().getY(), cube.getRotation().getZ());
        int index = 0;
        for (float angle : axes) {
            if (Math.abs(angle) > largestAxis) {
                largestAxis = Math.abs(angle);
                axis = index;
            }

            index++;
        }

        if (axis != -1) {
            final Vec3 rotation = cube.getRotation();
            rotation.setX(axis != 0 ? 0 : -rotation.getX());
            rotation.setY(axis != 1 ? 0 : -rotation.getY());
            rotation.setZ(axis != 2 ? 0 : rotation.getZ());
        }
    }
}
