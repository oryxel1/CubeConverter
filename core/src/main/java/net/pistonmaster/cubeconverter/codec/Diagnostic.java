package net.pistonmaster.cubeconverter.codec;

/** A problem in one input document. Paths include the source name when supplied. */
public record Diagnostic(Severity severity, String path, String message) {
    public enum Severity { WARNING, ERROR }

    @Override public String toString() { return path + ": " + message; }
}
