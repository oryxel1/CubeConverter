package net.pistonmaster.cubeconverter.codec;

/** A single failure, including the source file when the caller supplied one. */
public final class CodecException extends IllegalArgumentException {
    public CodecException(String path, String reason) {
        super(path + ": " + reason);
    }

    CodecException(String path, RuntimeException cause) {
        super(path + ": " + cause.getMessage(), cause);
    }
}
