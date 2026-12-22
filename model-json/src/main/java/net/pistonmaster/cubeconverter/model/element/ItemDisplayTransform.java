package net.pistonmaster.cubeconverter.model.element;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.util.element.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public record ItemDisplayTransform(Vec3 rotation, Vec3 translation, Vec3 scale,
                                   Vec3 rotationPivot, Vec3 scalePivot, Boolean fitToFrame) {
    public ItemDisplayTransform(Vec3 rotation, Vec3 translation, Vec3 scale,
                                Vec3 rotationPivot, Vec3 scalePivot) {
        this(rotation, translation, scale, rotationPivot, scalePivot, null);
    }

    public static ItemDisplayTransform parse(JsonObject fields) {
        final JsonArray scale = fields.getAsJsonArray("scale");
        return new ItemDisplayTransform(new Vec3(fields.getAsJsonArray("rotation")),
                new Vec3(fields.getAsJsonArray("translation")),
                scale == null ? new Vec3(1, 1, 1) : new Vec3(scale),
                new Vec3(fields.getAsJsonArray("rotation_pivot")),
                new Vec3(fields.getAsJsonArray("scale_pivot")),
                fields.has("fit_to_frame") ? fields.get("fit_to_frame").getAsBoolean() : null);
    }

    public JsonObject toBedrock() {
        final JsonObject result = new JsonObject();
        result.add("rotation", rotation.toJson());
        result.add("translation", translation.toJson());
        result.add("scale", scale.toJson());
        result.add("rotation_pivot", rotationPivot.toJson());
        result.add("scale_pivot", scalePivot.toJson());
        if (fitToFrame != null) result.addProperty("fit_to_frame", fitToFrame);
        return result;
    }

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
        final JsonObject result = new JsonObject();
        result.add("rotation", rotation.toJson());
        result.add("translation", new Vec3(offset.x, offset.y, offset.z).toJson());
        result.add("scale", scale.toJson());
        return result;
    }
}
