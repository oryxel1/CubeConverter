package net.pistonmaster.cubeconverter.model.element;

import net.pistonmaster.cubeconverter.util.ParentChain;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Index once per export. A missing parent ends the chain, and the first named bone wins. */
public final class BoneHierarchy {
    private final Map<String, Bone> names;

    public BoneHierarchy(Map<String, Bone> names) { this.names = names; }

    public static BoneHierarchy of(Iterable<Bone> bones) {
        var index = new HashMap<String, Bone>();
        for (var bone : bones) index.putIfAbsent(bone.getName(), bone);
        return new BoneHierarchy(index);
    }

    public List<Bone> ancestorsInclusive(Bone bone) {
        return ParentChain.collect(bone, Function.identity(), current -> {
            var name = current.getParent();
            return name == null || name.isEmpty() ? null : names.get(name);
        }, Integer.MAX_VALUE, "bone hierarchy");
    }
}
