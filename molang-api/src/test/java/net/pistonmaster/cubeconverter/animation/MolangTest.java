package net.pistonmaster.cubeconverter.animation;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class MolangTest {
    @Test void reusesProgramsAcrossActorsButNeverCachesQueryValues() throws IOException {
        var compiled = new ArrayList<String>();
        var runtime = new Molang<Map<String, Float>, String, Float, IOException>(source -> {
            if (!source.startsWith("q.")) throw new IOException("Invalid query");
            compiled.add(source);
            return source.substring(2);
        }, Map::get);
        assertEquals(2F, runtime.evaluate(Map.of("speed", 2F), "q.speed"));
        assertEquals(3F, runtime.evaluate(Map.of("speed", 3F), "q.speed"));
        assertEquals(1, compiled.size());
        assertThrows(IOException.class, () -> runtime.evaluate(Map.of(), "invalid"));
        Molang.Numbers<IOException> numbers = source -> runtime.evaluate(Map.of("speed", 4F), source);
        assertEquals(4F, numbers.value(new Expression.Script("q.speed")));
        assertEquals(7F, numbers.value(new Expression.Constant(7)));
    }
}
