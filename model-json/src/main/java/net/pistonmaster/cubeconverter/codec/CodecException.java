package net.pistonmaster.cubeconverter.codec;

/** A single failure, including the source file when the caller supplied one. */
public final class CodecException extends IllegalArgumentException {
    private final Diagnostic diagnostic;

    public CodecException(String path, String reason) {
        super(path + ": " + reason);
        diagnostic = new Diagnostic(Diagnostic.Severity.ERROR, path, reason);
    }

    CodecException(String path, RuntimeException cause) {
        this(path, cause.getMessage());
        initCause(cause);
    }

    public Diagnostic diagnostic() { return diagnostic; }
}
