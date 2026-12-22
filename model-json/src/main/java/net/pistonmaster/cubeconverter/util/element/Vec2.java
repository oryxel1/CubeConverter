package net.pistonmaster.cubeconverter.util.element;

import com.google.gson.JsonArray;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.Setter;
import net.pistonmaster.cubeconverter.codec.GeometryCodecs;

@AllArgsConstructor
@Getter
@Setter
public class Vec2 {
    private float x, y;

    public final Vec2 add(final Vec2 position2V) {
        return this.add(position2V.x, position2V.y);
    }

    public final Vec2 add(float x, float y) {
        return new Vec2(this.x + x, this.y + y);
    }

    @Override
    public Vec2 clone() {
        return this.add(0, 0);
    }

    public final JsonArray toJson() {
        return GeometryCodecs.VEC2.encode(this).getAsJsonArray();
    }
}
