package net.pistonmaster.cubeconverter.animation;

import net.pistonmaster.cubeconverter.codec.JsonCodec;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;

import java.util.List;

/** Shared scalar and vector forms for particle expressions. */
public final class ExpressionCodec {
    private ExpressionCodec() {}

    public static final JsonCodec<Expression> SCALAR = ExpressionReader.CODEC;
    public static final JsonCodec<Expression> FLAG = SCALAR;

    public static JsonCodec<List<Expression>> vector(int size) {
        return SCALAR.listOfSize(size);
    }

    public static final JsonCodec<List<Expression>> VEC2 = vector(2);
    public static final JsonCodec<List<Expression>> VEC3 = vector(3);
    public static final JsonDecoder<List<Expression>> NORMAL = VEC3.when(value -> value.isJsonArray(), in -> {
        int axis = switch (in.required().getAsString()) {
            case "x" -> 0;
            case "y" -> 1;
            case "z" -> 2;
            default -> throw in.expected("axis or three-component normal");
        };
        return List.of(new Expression.Constant(axis == 0 ? 1 : 0), new Expression.Constant(axis == 1 ? 1 : 0),
                new Expression.Constant(axis == 2 ? 1 : 0));
    });

    public static final JsonDecoder<List<Expression>> COLOR = SCALAR.list(3, 4).<List<Expression>>map(channels ->
            channels.size() == 4 ? channels : List.of(channels.get(0), channels.get(1), channels.get(2),
                    new Expression.Constant(1))).when(value -> value.isJsonArray(), in -> {
        String hex = in.required().getAsString();
        if (!hex.matches("#[a-fA-F0-9]{6}(?:[a-fA-F0-9]{2})?")) throw in.expected("#RRGGBB or #AARRGGBB");
        long packed = Long.parseLong(hex.substring(1), 16);
        return List.of(channel(packed, 16), channel(packed, 8), channel(packed, 0),
                hex.length() == 7 ? new Expression.Constant(1) : channel(packed, 24));
    });

    private static Expression channel(long packed, int shift) {
        return new Expression.Constant((packed >>> shift & 255) / 255F);
    }
}
