package net.pistonmaster.cubeconverter.codec;

import java.util.List;

/** A partial value is available only when the reader explicitly allowed recovery. */
public record DecodeResult<T>(T value, List<Diagnostic> diagnostics) {
    public DecodeResult {
        diagnostics = List.copyOf(diagnostics);
    }

    public static <T> DecodeResult<T> success(T value) { return new DecodeResult<>(value, List.of()); }

    public static <T> DecodeResult<T> error(String reason) {
        return new DecodeResult<>(null, List.of(new Diagnostic(Diagnostic.Severity.ERROR, "$", reason)));
    }

    public List<Diagnostic> errors() {
        return diagnostics.stream().filter(d -> d.severity() == Diagnostic.Severity.ERROR).toList();
    }

    public boolean successful() {
        return diagnostics.stream().noneMatch(d -> d.severity() == Diagnostic.Severity.ERROR);
    }

    public T getOrThrow() {
        if (!successful()) throw new IllegalArgumentException(errors().toString());
        return value;
    }
}
