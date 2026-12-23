package net.pistonmaster.cubeconverter.codec;

/** Bind external format parameters once for both reading and writing. */
@FunctionalInterface
public interface ContextualCodec<C, T> {
    JsonCodec<T> bind(C context);
}
