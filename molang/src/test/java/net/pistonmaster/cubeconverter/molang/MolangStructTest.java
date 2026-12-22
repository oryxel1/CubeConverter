package net.pistonmaster.cubeconverter.molang;

import net.pistonmaster.cubeconverter.molang.runtime.Scope;
import net.pistonmaster.cubeconverter.molang.runtime.value.MolangColor;
import net.pistonmaster.cubeconverter.molang.runtime.value.MolangUv;
import net.pistonmaster.cubeconverter.molang.runtime.value.MutableObjectBinding;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MolangStructTest {
    @Test void compiledQueriesReadColorAndTextureCoordinateMembers() throws Exception {
        var scope = Scope.create();
        var query = new MutableObjectBinding();
        scope.set("q", query);
        query.set("color", MolangColor.fromArgb(0x80ff0040));
        query.set("uv", new MolangUv(2, 3));
        var expression = MoLangEngine.parse("q.color.r * q.uv.u + q.color.a * q.uv.v");
        assertEquals(2F + 128F / 255F * 3F, MoLangEngine.createReusableEvaluation(scope).eval(expression).getAsNumber());
    }
}
