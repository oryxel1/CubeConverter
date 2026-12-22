package net.pistonmaster.cubeconverter.util.element;

import com.google.gson.JsonArray;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.Setter;
import lombok.ToString;
import net.pistonmaster.cubeconverter.util.math.MathUtil;

@AllArgsConstructor
@ToString
@Getter
@Setter
public final class Vec3 {
    private float x, y, z;

    public Vec3(final JsonArray array) {
        if (array == null) {
            this.x = this.y = this.z = 0;
            return;
        }

        this.x = array.get(0).getAsFloat();
        this.y = array.get(1).getAsFloat();
        this.z = array.get(2).getAsFloat();
    }

    public Vec3(final float[] array) {
        this.x = array[0];
        this.y = array[1];
        this.z = array[2];
    }

    public static Vec3 zero() {
        return new Vec3(0, 0, 0);
    }

    public static Vec3 fromOrigin(final JsonArray origin, final JsonArray size) {
        float x = -(origin.get(0).getAsFloat() + size.get(0).getAsFloat()),
                y = origin.get(1).getAsFloat(), z = origin.get(2).getAsFloat();
        return new Vec3(x, y, z);
    }

    public Vec3 getJavaOverlap() {
        final Vec3 overlap = new Vec3(0, 0, 0);
        overlap.setX(Math.abs(this.x - MathUtil.clamp(this.x, -16, 32)));
        overlap.setY(Math.abs(this.y - MathUtil.clamp(this.y, -16, 32)));
        overlap.setZ(Math.abs(this.z - MathUtil.clamp(this.z, -16, 32)));
        return overlap;
    }

    public void scale(float scale) {
        this.x = this.x * scale;
        this.y = this.y * scale;
        this.z = this.z * scale;
    }

    public Vec3 multiply(float x, float y, float z) {
        Vec3 position3V = clone();
        position3V.x = this.x * x;
        position3V.y = this.y * y;
        position3V.z = this.z * z;
        return position3V;
    }

    public void set(final Vec3 position3V) {
        this.set(position3V.x, position3V.y, position3V.z);
    }

    public void set(float x, float y, float z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public Vec3 add(final Vec3 position3V) {
        return this.add(position3V.x, position3V.y, position3V.z);
    }

    public Vec3 add(float x, float y, float z) {
        return new Vec3(this.x + x, this.y + y, this.z + z);
    }

    public Vec3 subtract(final Vec3 position3V) {
        return this.subtract(position3V.x, position3V.y, position3V.z);
    }

    public Vec3 subtract(float x, float y, float z) {
        return new Vec3(this.x - x, this.y - y, this.z - z);
    }

    public Vec3 asJavaPosition(final Vec3 size) {
        return new Vec3(-(this.x + size.x), this.y, this.z).withJavaOffset();
    }

    public Vec3 asBedrockPosition(final Vec3 size) {
        final float newX = this.x - 8;

        return new Vec3(-newX - size.x, this.y, this.z - 8);
    }

    public Vec3 withJavaOffset() {
        return new Vec3(this.x + 8, this.y, this.z + 8);
    }

    public boolean isZero() {
        return this.x == 0 && this.y == 0 && this.z == 0;
    }

    public float[] toArray() {
        return new float[] {this.x, this.y, this.z};
    }

    @Override
    public Vec3 clone() {
        return this.add(0, 0, 0);
    }

    public JsonArray toJson() {
        final JsonArray array = new JsonArray();
        array.add(this.x);
        array.add(this.y);
        array.add(this.z);
        return array;
    }
}