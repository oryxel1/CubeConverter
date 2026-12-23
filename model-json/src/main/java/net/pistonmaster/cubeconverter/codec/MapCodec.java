package net.pistonmaster.cubeconverter.codec;

import java.util.Set;

/** A named field or an inline fragment that shares its owner's object and diagnostic path. */
public interface MapCodec<O, V> extends JsonEncoder.Field<O> {
    V read(JsonInput input);
    void collectNames(Set<String> names);
}
