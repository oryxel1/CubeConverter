package net.pistonmaster.cubeconverter.util.element;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import lombok.AccessLevel;
import lombok.Getter;
import net.pistonmaster.cubeconverter.codec.GeometryCodecs;
import net.pistonmaster.cubeconverter.util.minecraft.UVUtil;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Getter
public final class UVMap {
    private final UVType uvType;
    private record Box(float x, float y, float z, float u, float v, boolean mirror) {}
    @Getter(AccessLevel.NONE)
    private Box box;
    private final Map<Direction, Float[]> uvMap = new EnumMap<>(Direction.class);
    private final Map<Direction, Float> uvRotation = new EnumMap<>(Direction.class);

    private final Map<Direction, String> materialInstances = new EnumMap<>(Direction.class);

    private UVMap(UVType uvType) {
        this.uvType = uvType;
    }

    public void mirrorForJava() {
        if (uvType == UVType.BOX) {
            // Box expansion already reversed U within each face. Exchange the side strips once.
            swapSides(uvMap);
            swapSides(uvRotation);
            swapSides(materialInstances);
        } else {
            mirrorPerFace();
        }
    }

    public void mirrorPerFace() {
        if (uvType != UVType.PERFACE) return;
        swapSides(uvMap);
        swapSides(uvRotation);
        swapSides(materialInstances);
        reflectU();
    }

    /** Box expansion pre-reflects U, whereas explicit faces leave that to the cube mirror flag. */
    public UVMap authoredFaces() {
        if (box == null || !box.mirror) return this;
        final UVMap copy = clone();
        copy.reflectU();
        return copy;
    }

    private void reflectU() {
        uvMap.forEach((face, uv) -> {
            if (uv == null) return;
            final Float u = uv[0];
            uv[0] = uv[2];
            uv[2] = u;
        });
        uvRotation.replaceAll((face, rotation) -> (360 - rotation) % 360);
    }

    private static <T> void swapSides(final Map<Direction, T> faces) {
        final T east = faces.remove(Direction.EAST);
        final T west = faces.remove(Direction.WEST);
        if (east != null) faces.put(Direction.WEST, east);
        if (west != null) faces.put(Direction.EAST, west);
    }

    public void rotate(final Direction direction, final int roll) {
        final Float[] uv = this.uvMap.get(direction);
        if (uv == null) {
            return;
        }

        float rotation = (this.uvRotation.getOrDefault(direction, 0F) + roll * 90) % 360;
        if (rotation < 0) rotation += 360;
        this.uvRotation.put(direction, rotation);
    }

    public UVMap toJavaPerfaceUV(final float textureWidth, final float textureHeight) {
        if (!Float.isFinite(textureWidth) || !Float.isFinite(textureHeight) || textureWidth <= 0 || textureHeight <= 0) {
            throw new IllegalArgumentException("Expected positive finite texture dimensions");
        }
        final UVMap map = new UVMap(UVType.PERFACE);

        for (final Map.Entry<Direction, Float[]> entry : this.uvMap.entrySet()) {
            if (entry.getValue() == null) {
                continue;
            }

            final Float[] uv = entry.getValue().clone();

            for (int i = 0; i < uv.length; i++) {
                uv[i] = uv[i] * 16 / (i % 2 == 0 ? textureWidth : textureHeight);
            }

            map.getUvMap().put(entry.getKey(), uv);
        }

        map.materialInstances.putAll(materialInstances);
        map.getUvRotation().putAll(this.uvRotation);
        return map;
    }

    public static UVMap fromBoxUV(final Vec3 size, final Float[] offset, final boolean mirror) {
        final UVMap map = new UVMap(UVType.BOX);
        map.box = new Box(size.getX(), size.getY(), size.getZ(), offset[0], offset[1], mirror);
        final List<UVUtil.Face> faces = UVUtil.toUvFaces(size, mirror);

        for (UVUtil.Face face : faces) {
            map.getUvMap().put(face.getDirection(), new Float[] { face.getStart().getX() + offset[0], face.getStart().getY() + offset[1], face.getEnd().getX() + offset[0], face.getEnd().getY() + offset[1] });
        }
        return map;
    }

    /** A face edit takes precedence over the compact box layout. */
    public Vec2 boxOrigin() {
        if (box == null || !uvRotation.isEmpty() || !materialInstances.isEmpty()) return null;
        final UVMap original = fromBoxUV(new Vec3(box.x, box.y, box.z), new Float[]{box.u, box.v}, box.mirror);
        for (Direction side : Direction.values()) {
            if (!Arrays.equals(uvMap.get(side), original.uvMap.get(side))) return null;
        }
        return new Vec2(box.u, box.v);
    }

    /** Refresh a copy before inflation, which changes bounds but not texture dimensions. */
    public void resizeBox(Vec3 size) {
        if (box == null || (size.getX() == box.x && size.getY() == box.y && size.getZ() == box.z)) return;
        if (boxOrigin() == null) return;
        final UVMap resized = fromBoxUV(size, new Float[]{box.u, box.v}, box.mirror);
        uvMap.putAll(resized.uvMap);
        box = resized.box;
    }

    public static UVMap fromPerfaceUV(final JsonObject object) {
        final JsonObject uv = object.getAsJsonObject("uv");
        final UVMap map = new UVMap(UVType.PERFACE);
        if (uv == null) {
            return map;
        }

        final Vec3 size = new Vec3(object.getAsJsonArray("size"));
        for (final Direction direction : Direction.values()) {
            final String name = direction.name().toLowerCase(Locale.ROOT);
            if (!uv.has(name)) continue;
            final JsonObject face = uv.getAsJsonObject(name);
            map.uvMap.put(direction, getUVDirection(face, direction, size));
            if (face.has("material_instance") && face.get("material_instance").isJsonPrimitive()) {
                map.materialInstances.put(direction, face.get("material_instance").getAsString());
            }
            if (face.has("uv_rotation")) {
                map.uvRotation.put(direction, face.get("uv_rotation").getAsFloat());
            }
        }
        return map;
    }

    private static Float[] getUVDirection(final JsonObject object, final Direction direction, final Vec3 size) {
        if (object == null) {
            return new Float[] { 0F, 0F, 0F, 0F };
        }

        final JsonArray arrayUv = object.getAsJsonArray("uv");
        final JsonArray arrayUvSize = object.getAsJsonArray("uv_size");

        var dimensions = arrayUvSize == null ? null : GeometryCodecs.VEC2.decode(arrayUvSize, "uv_size");
        final float width = dimensions != null ? dimensions.getX()
                : direction == Direction.EAST || direction == Direction.WEST ? size.getZ() : size.getX();
        final float height = dimensions != null ? dimensions.getY()
                : direction == Direction.UP || direction == Direction.DOWN ? size.getZ() : size.getY();
        var uv = GeometryCodecs.VEC2.decode(arrayUv, "uv");
        final float u = uv.getX(), v = uv.getY();
        return new Float[] {u, v, u + width, v + height};
    }

    @Override
    public UVMap clone() {
        final UVMap map = new UVMap(this.uvType);
        map.box = box;

        for (final Map.Entry<Direction, Float[]> entry : this.uvMap.entrySet()) {
            if (entry.getValue() == null) {
                continue;
            }

            map.getUvMap().put(entry.getKey(), new Float[] {entry.getValue()[0], entry.getValue()[1], entry.getValue()[2], entry.getValue()[3]});
        }

        map.materialInstances.putAll(materialInstances);
        map.getUvRotation().putAll(this.uvRotation);

        return map;
    }

    public enum UVType {
        PERFACE, BOX
    }
}
