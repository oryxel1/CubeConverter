package net.pistonmaster.cubeconverter.codec;

@FunctionalInterface
public interface Decoder<I, T> {
    T decode(I input);
}
