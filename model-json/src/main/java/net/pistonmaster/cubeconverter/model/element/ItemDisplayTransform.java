package net.pistonmaster.cubeconverter.model.element;

import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.JsonCodec;
import net.pistonmaster.cubeconverter.codec.JsonOutput;
import net.pistonmaster.cubeconverter.util.element.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import static net.pistonmaster.cubeconverter.codec.GeometryCodecs.VEC3;
import static net.pistonmaster.cubeconverter.codec.JsonCodecs.BOOLEAN;
import static net.pistonmaster.cubeconverter.codec.JsonField.field;

public record ItemDisplayTransform(Vec3 rotation, Vec3 translation, Vec3 scale,
                                   Vec3 rotationPivot, Vec3 scalePivot, Boolean fitToFrame) {
    public ItemDisplayTransform(Vec3 rotation, Vec3 translation, Vec3 scale,
                                Vec3 rotationPivot, Vec3 scalePivot) {
        this(rotation, translation, scale, rotationPivot, scalePivot, null);
    }

    public static final JsonCodec<ItemDisplayTransform> CODEC = JsonCodec.object(
            field("rotation", VEC3, ItemDisplayTransform::rotation).defaultFrom(Vec3::zero),
            field("translation", VEC3, ItemDisplayTransform::translation).defaultFrom(Vec3::zero),
            field("scale", VEC3, ItemDisplayTransform::scale).defaultFrom(() -> new Vec3(1, 1, 1)),
            field("rotation_pivot", VEC3, ItemDisplayTransform::rotationPivot).defaultFrom(Vec3::zero),
            field("scale_pivot", VEC3, ItemDisplayTransform::scalePivot).defaultFrom(Vec3::zero),
            field("fit_to_frame", BOOLEAN, ItemDisplayTransform::fitToFrame).optional(),
            ItemDisplayTransform::new);

    public static ItemDisplayTransform parse(JsonObject fields) { return CODEC.decode(fields); }
    public JsonObject toBedrock() { return CODEC.encode(this).getAsJsonObject(); }

    public JsonObject toJava() {
        // Java has no separate pivots. Fold their contribution into translation in model units.
        final Vector3f offset = new Matrix4f()
                .translation(translation.getX(), translation.getY(), translation.getZ())
                .translate(rotationPivot.getX(), rotationPivot.getY(), rotationPivot.getZ())
                .rotateXYZ((float) Math.toRadians(rotation.getX()), (float) Math.toRadians(rotation.getY()),
                        (float) Math.toRadians(rotation.getZ()))
                .translate(-rotationPivot.getX(), -rotationPivot.getY(), -rotationPivot.getZ())
                .translate(scalePivot.getX(), scalePivot.getY(), scalePivot.getZ())
                .scale(scale.getX(), scale.getY(), scale.getZ())
                .translate(-scalePivot.getX(), -scalePivot.getY(), -scalePivot.getZ())
                .getTranslation(new Vector3f());
        return JsonOutput.object()
                .put("rotation", VEC3, rotation)
                .put("translation", VEC3, new Vec3(offset.x, offset.y, offset.z))
                .put("scale", VEC3, scale)
                .build();
    }
}
