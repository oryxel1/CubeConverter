package net.pistonmaster.cubeconverter.converter;

import net.pistonmaster.cubeconverter.model.impl.java.JavaItemModel;

import java.util.List;

public record ItemExportResult(JavaItemModel model, List<Diagnostic> diagnostics) {
    public ItemExportResult {
        diagnostics = List.copyOf(diagnostics);
    }

    public enum Issue { ROTATION_ADJUSTED, MODEL_SCALED, MISSING_SPRITE, MISSING_PARENT, MISSING_TEXTURE, UNSUPPORTED_DISPLAY_CONTEXT }

    /** Model-wide diagnostics have no bone or cube index. */
    public record Diagnostic(Issue issue, String bone, Integer cube) {}
}
