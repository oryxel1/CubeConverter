package net.pistonmaster.cubeconverter.model.impl.java;

import net.pistonmaster.cubeconverter.codec.JsonCodec;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.ReferenceCodec;

import java.util.function.Function;

/** Java texture paths and indirections, including CubeConverter's editable material slots. */
public sealed interface TextureReference {
    record Direct(String path) implements TextureReference {}
    record Alias(String name) implements TextureReference {}
    record Material(String name) implements TextureReference {
        public String key() { return "material_" + name; }
    }

    JsonCodec<TextureReference> CODEC = JsonCodecs.STRING.xmap(TextureReference::parse, TextureReference::wire);

    ReferenceCodec<TextureReference> REFERENCES = new ReferenceCodec<>(CODEC,
            reference -> reference instanceof Direct ? null : reference.keyName());

    static TextureReference parse(String value) {
        if (!value.startsWith("#")) return new Direct(value);
        return fromKey(value.substring(1));
    }

    static TextureReference fromKey(String key) {
        if (key.startsWith("material_") && key.length() > "material_".length())
            return new Material(key.substring("material_".length()));
        return new Alias(key);
    }

    private String keyName() {
        return this instanceof Material material ? material.key() : ((Alias) this).name();
    }

    default String wire() {
        return this instanceof Direct direct ? direct.path() : "#" + keyName();
    }

    /** Preview uses the missing key as a fallback and leaves cycles as references. */
    default String resolve(Function<String, String> bindings) {
        return REFERENCES.resolve(this, key -> {
            String next = bindings.apply(key);
            return next == null ? null : parse(next);
        }, Direct::new).wire();
    }
}
