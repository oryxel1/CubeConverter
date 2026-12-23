package net.pistonmaster.cubeconverter.ui;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonPrimitive;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class UiExpressionsTest {
    @Test
    void resolvesVariablesWithoutEnablingClientRecovery() {
        var bindings = new UiBindings();
        assertEquals(7, bindings.resolveValue(new JsonPrimitive("($count * 2 + 1)"),
                Map.of("$count", new JsonPrimitive(3)), 0).getAsInt());
        assertThrows(IllegalArgumentException.class, () -> UiExpressions.evaluate("(1 + 2))", Map.of()));
    }
}
