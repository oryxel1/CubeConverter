package net.pistonmaster.cubeconverter.codec;

import net.pistonmaster.cubeconverter.util.element.Vec2;
import net.pistonmaster.cubeconverter.util.element.Vec3;

import static net.pistonmaster.cubeconverter.codec.JsonCodecs.FLOAT;

public final class GeometryCodecs {
    private GeometryCodecs() {}

    public static final JsonCodec<Vec2> VEC2 = JsonCodec.tuple(
            FLOAT, Vec2::getX, FLOAT, Vec2::getY, Vec2::new);
    public static final JsonCodec<Vec3> VEC3 = JsonCodec.tuple(
            FLOAT, Vec3::getX, FLOAT, Vec3::getY, FLOAT, Vec3::getZ, Vec3::new);

    /** Read a scalar scale or three axes. Always write explicit axes. */
    public static final JsonCodec<Vec3> UNIFORM_VEC3 = JsonCodec.of(VEC3::encode,
            VEC3.when(value -> value != null && value.isJsonArray(),
                    JsonCodecs.NUMBER.map(n -> new Vec3(n, n, n))));
}
