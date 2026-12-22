package net.pistonmaster.cubeconverter.model.element;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import net.pistonmaster.cubeconverter.util.element.Vec3;

import java.util.LinkedHashMap;
import java.util.Map;

@RequiredArgsConstructor
@Getter
@Setter
public class Bone {
    private String parent = "";

    private final String name;
    private final Vec3 pivot;
    private final Vec3 rotation;

    private final BoneGeometry geometry = new BoneGeometry();
    private final Map<Integer, Cube> cubes = new LinkedHashMap<>();

    @Override
    public Bone clone() {
        final Bone parent = new Bone(name, pivot.clone(), rotation.clone());
        for (final Map.Entry<Integer, Cube> entry : this.cubes.entrySet()) {
            parent.cubes.put(entry.getKey(), entry.getValue().clone());
        }
        parent.geometry.read(geometry.toJson());
        parent.setParent(this.parent);

        return parent;
    }
}