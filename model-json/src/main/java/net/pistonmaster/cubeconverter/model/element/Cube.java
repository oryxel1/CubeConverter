package net.pistonmaster.cubeconverter.model.element;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import net.pistonmaster.cubeconverter.util.element.Vec3;
import net.pistonmaster.cubeconverter.util.element.UVMap;

@RequiredArgsConstructor
@Getter
@Setter
public final class Cube {
    private String parent = "";
    private float inflate = 0;

    private final Vec3 pivot, position, size;
    private final Vec3 rotation;
    private final boolean mirror;
    private final UVMap uvMap;

    // Java Only.
    public void inflate() {
        this.position.set(this.position.add(-this.inflate, -this.inflate, -this.inflate));
        final float growth = 2 * this.inflate;
        this.size.set(this.size.add(growth, growth, growth));
    }

    public String getAxis() {
        return this.rotation.getX() != 0 ? "x" : this.rotation.getY() != 0 ? "y" : "z";
    }

    public int getAxisIndex() {
        return this.rotation.getX() != 0 ? 0 : this.rotation.getY() != 0 ? 1 : 2;
    }

    public boolean isThereOneAngleOnly() {
        boolean xOnly = this.rotation.getX() != 0 && this.rotation.getY() == 0 && this.rotation.getZ() == 0;
        boolean yOnly = this.rotation.getY() != 0 && this.rotation.getX() == 0 && this.rotation.getZ() == 0;
        boolean zOnly = this.rotation.getZ() != 0 && this.rotation.getX() == 0 && this.rotation.getY() == 0;
        return xOnly || yOnly || zOnly;
    }

    @Override
    public Cube clone() {
        final Cube cube = new Cube(pivot.clone(), position.clone(), size.clone(), rotation.clone(), mirror, uvMap.clone());
        cube.setParent(parent);
        cube.setInflate(inflate);

        return cube;
    }
}