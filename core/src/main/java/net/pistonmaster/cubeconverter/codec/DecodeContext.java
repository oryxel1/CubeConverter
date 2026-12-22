package net.pistonmaster.cubeconverter.codec;

import java.util.Objects;
import java.util.function.Consumer;

/** Immutable per-document settings. Reader-specific limits stay with the host that supplies them. */
public record DecodeContext(FormatVersion formatVersion, Consumer<Diagnostic> diagnostics) {
    public static final DecodeContext DEFAULT = new DecodeContext(null, ignored -> {});

    public DecodeContext { Objects.requireNonNull(diagnostics); }

    public DecodeContext withVersion(FormatVersion version) { return new DecodeContext(version, diagnostics); }
    public DecodeContext reportingTo(Consumer<Diagnostic> sink) { return new DecodeContext(formatVersion, sink); }
}
