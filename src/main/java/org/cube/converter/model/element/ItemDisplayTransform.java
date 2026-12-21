package org.cube.converter.model.element;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.cube.converter.util.element.Position3V;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public record ItemDisplayTransform(Position3V rotation, Position3V translation, Position3V scale,
                                   Position3V rotationPivot, Position3V scalePivot, Boolean fitToFrame) {
    public ItemDisplayTransform(Position3V rotation, Position3V translation, Position3V scale,
                                Position3V rotationPivot, Position3V scalePivot) {
        this(rotation, translation, scale, rotationPivot, scalePivot, null);
    }

    public static ItemDisplayTransform parse(JsonObject fields) {
        final JsonArray scale = fields.getAsJsonArray("scale");
        return new ItemDisplayTransform(new Position3V(fields.getAsJsonArray("rotation")),
                new Position3V(fields.getAsJsonArray("translation")),
                scale == null ? new Position3V(1, 1, 1) : new Position3V(scale),
                new Position3V(fields.getAsJsonArray("rotation_pivot")),
                new Position3V(fields.getAsJsonArray("scale_pivot")),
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
        result.add("translation", new Position3V(offset.x, offset.y, offset.z).toJson());
        result.add("scale", scale.toJson());
        return result;
    }
}
