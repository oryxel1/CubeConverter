package net.pistonmaster.cubeconverter.util.element;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import lombok.AccessLevel;
import lombok.Getter;
import net.pistonmaster.cubeconverter.codec.ContextualCodec;
import net.pistonmaster.cubeconverter.codec.GeometryCodecs;
import net.pistonmaster.cubeconverter.codec.JsonCodec;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonEncoder;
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

    private static final JsonEncoder<Face> FACE = JsonEncoder.object(
            GeometryCodecs.VEC2.field("uv", Face::origin),
            GeometryCodecs.VEC2.field("uv_size", Face::size),
            JsonCodecs.FLOAT.optionalField("uv_rotation", Face::rotation),
            JsonCodecs.STRING.optionalField("material_instance", Face::material));

    private static final JsonEncoder<Map<Direction, Face>> FACES = FACE.keyed(side -> side.name().toLowerCase(Locale.ROOT));

    /** Keep box origins intact so a second export does not mirror expanded faces again. */
    public static final JsonEncoder<UVMap> ENCODER = (out, layout) -> {
        Vec2 origin = layout.boxOrigin();
        if (origin != null) GeometryCodecs.VEC2.encode(out, origin);
        else FACES.encode(out, layout.authoredFaces().faceDefinitions());
    };

    private Map<Direction, Face> faceDefinitions() {
        var faces = new EnumMap<Direction, Face>(Direction.class);
        uvMap.forEach((side, uv) -> {
            if (uv != null) faces.put(side, new Face(new Vec2(uv[0], uv[1]), new Vec2(uv[2] - uv[0], uv[3] - uv[1]),
                    materialInstances.get(side), uvRotation.get(side)));
        });
        return faces;
    }

    private record FaceContext(Direction side, Vec3 size) {}
    private static final ContextualCodec<FaceContext, Face> FACE_CODEC = context ->
            JsonCodec.of(FACE, Face.decoder(context.side, context.size));

    // Bedrock keeps the face and uses zero turns after a malformed rotation.
    private static final JsonDecoder<Float> FACE_ROTATION = in -> {
        if (in.value().isJsonPrimitive() && in.value().getAsJsonPrimitive().isNumber()) {
            double angle = in.value().getAsDouble();
            if (angle == 0 || angle == 90 || angle == 180 || angle == 270) return (float) angle;
        }
        in.warn("Invalid UV rotation, using zero turns");
        return 0F;
    };

    private record Face(Vec2 origin, Vec2 size, String material, Float rotation) {
        Float[] bounds() {
            return new Float[]{origin.getX(), origin.getY(), origin.getX() + size.getX(), origin.getY() + size.getY()};
        }

        static JsonDecoder<Face> decoder(Direction side, Vec3 cube) {
            float width = side == Direction.EAST || side == Direction.WEST ? cube.getZ() : cube.getX();
            float height = side == Direction.UP || side == Direction.DOWN ? cube.getZ() : cube.getY();
            return JsonDecoder.recordOf(
                    GeometryCodecs.VEC2.required("uv"),
                    GeometryCodecs.VEC2.defaulted("uv_size", new Vec2(width, height)),
                    JsonCodecs.TEXT.when(JsonElement::isJsonPrimitive, in -> null).optional("material_instance"),
                    FACE_ROTATION.optional("uv_rotation"), Face::new);
        }
    }

    public static UVMap fromPerfaceUV(final JsonObject object) {
        if (!object.has("uv")) return new UVMap(UVType.PERFACE);
        return perFace(new Vec3(object.getAsJsonArray("size"))).decode(object);
    }

    public static JsonDecoder<UVMap> perFace(Vec3 size) {
        return JsonDecoder.dependentMap(Direction.class, side -> side.name().toLowerCase(Locale.ROOT),
                side -> FACE_CODEC.bind(new FaceContext(side, size))).defaulted("uv", Map.of()).map(UVMap::faces);
    }

    private static UVMap faces(Map<Direction, Face> faces) {
        var map = new UVMap(UVType.PERFACE);
        faces.forEach((side, face) -> {
            map.uvMap.put(side, face.bounds());
            if (face.material() != null) map.materialInstances.put(side, face.material());
            if (face.rotation() != null) map.uvRotation.put(side, face.rotation());
        });
        return map;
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
