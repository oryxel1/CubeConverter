package net.pistonmaster.cubeconverter.model;

import com.google.gson.JsonObject;
import lombok.Getter;
import lombok.experimental.Accessors;
import lombok.RequiredArgsConstructor;
import net.pistonmaster.cubeconverter.model.element.Bone;
import net.pistonmaster.cubeconverter.util.element.Vec2;

import java.util.ArrayList;
import java.util.List;

@RequiredArgsConstructor
@Getter
@Accessors(fluent = true)
public abstract class Model {
    protected final List<Bone> bones = new ArrayList<>();
    protected final Vec2 textureSize;

    public abstract JsonObject toJson();
}