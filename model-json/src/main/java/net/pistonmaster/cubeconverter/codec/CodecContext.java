package net.pistonmaster.cubeconverter.codec;

/** Host parameters paired with the current field, document version and diagnostic sink. */
public record CodecContext<C>(C parameters, JsonInput input) {
    public FormatVersion version() { return input.context().formatVersion(); }
    public void warn(String message) { input.warn(message); }
}
