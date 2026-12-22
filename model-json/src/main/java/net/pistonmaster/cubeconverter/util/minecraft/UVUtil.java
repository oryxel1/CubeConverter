package net.pistonmaster.cubeconverter.util.minecraft;

import lombok.Getter;
import lombok.Setter;
import net.pistonmaster.cubeconverter.util.element.Direction;
import net.pistonmaster.cubeconverter.util.element.Vec2;
import net.pistonmaster.cubeconverter.util.element.Vec3;

import java.util.Arrays;
import java.util.List;

public class UVUtil {
    public static List<Face> toUvFaces(final Vec3 size, boolean mirror) {
        Face face = new Face(Direction.DOWN, new Vec2(size.getZ() + size.getX() * 2, 0), new Vec2(-size.getX(), size.getZ()), mirror);
        Face face1 = new Face(Direction.UP, new Vec2(size.getZ() + size.getX(), size.getZ()), new Vec2( -size.getX(), -size.getZ()), mirror);

        return Arrays.asList(
                mirror ? face1 : face,
                mirror ? face : face1,
                new Face(Direction.NORTH, new Vec2(size.getZ(), size.getZ()), new Vec2(size.getX(), size.getY()), mirror),
                new Face(Direction.SOUTH, new Vec2(size.getZ() * 2 + size.getX(), size.getZ()), new Vec2(size.getX(), size.getY()), mirror),
                new Face(Direction.WEST, new Vec2(size.getZ() + size.getX(), size.getZ()), new Vec2(size.getZ(), size.getY()), mirror),
                new Face(Direction.EAST, new Vec2(0, size.getZ()), new Vec2(size.getZ(), size.getY()), mirror));
    }

    @Getter
    @Setter
    public static class Face {
        private final Direction direction;
        private Vec2 start, end;

        public Face(Direction direction, Vec2 position, Vec2 size, boolean mirror) {
            this.direction = direction;

            if (mirror) {
                position = position.add(size.getX(), 0);
                size.setX(-size.getX());
            }

            this.start = position;
            this.end = position.add(size);
        }
    }
}