package net.pistonmaster.cubeconverter.demo;

import net.pistonmaster.cubeconverter.data.bedrock.controller.RenderEvaluation;
import net.pistonmaster.cubeconverter.resource.TgaTexture;
import org.teavm.jso.JSExportClasses;
import org.teavm.jso.typedarrays.Int32Array;
import org.teavm.jso.JSObject;
import org.teavm.jso.core.JSArray;
import org.teavm.jso.core.JSBoolean;
import org.teavm.jso.core.JSMapLike;
import org.teavm.jso.core.JSNumber;
import org.teavm.jso.core.JSObjects;
import org.teavm.jso.core.JSString;
import org.teavm.jso.typedarrays.Float32Array;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Expose fresh matrices as typed arrays. Pack-defined keys must never inherit Object.prototype. */
@JSExportClasses({Viewer.class, Studio.class})
public final class Browser {
    private Browser() {}

    private static <T> JSObject dictionary(Map<String, T> values, Function<T, JSObject> convert) {
        JSMapLike<JSObject> result = JSObjects.createWithoutProto();
        values.forEach((key, value) -> result.set(key, convert.apply(value)));
        return result;
    }

    private static <T> JSObject array(List<T> values, Function<T, JSObject> convert) {
        var result = new JSArray<JSObject>();
        for (var value : values) result.push(convert.apply(value));
        return result;
    }

    static JSObject image(TgaTexture image) {
        JSMapLike<JSObject> result = JSObjects.createWithoutProto();
        result.set("width", JSNumber.valueOf(image.width()));
        result.set("height", JSNumber.valueOf(image.height()));
        result.set("argb", Int32Array.fromJavaArray(image.argb()));
        return result;
    }

    static JSObject frame(Viewer.Frame frame) {
        JSMapLike<JSObject> result = JSObjects.createWithoutProto();
        result.set("poses", dictionary(frame.poses(), matrices -> {
            var poses = new JSArray<Float32Array>();
            for (float[] matrix : matrices) poses.push(Float32Array.fromJavaArray(matrix));
            return poses;
        }));
        result.set("locators", dictionary(frame.locators(), points -> dictionary(points, Float32Array::fromJavaArray)));
        if (frame.layers() != null) result.set("layers", array(frame.layers(), Browser::layer));
        result.set("effects", array(frame.effects(), Browser::effect));
        result.set("state", JSString.valueOf(frame.state()));
        result.set("finished", JSBoolean.valueOf(frame.finished()));
        result.set("hideItem", JSBoolean.valueOf(frame.hideItem()));
        result.set("hurt", JSBoolean.valueOf(frame.hurt()));
        result.set("onFire", JSBoolean.valueOf(frame.onFire()));
        if (frame.item() != null) result.set("item", JSString.valueOf(frame.item()));
        return result;
    }

    private static JSObject layer(Surfaces.Layer layer) {
        JSMapLike<JSObject> result = JSObjects.createWithoutProto();
        result.set("geometry", JSString.valueOf(layer.geometry()));
        result.set("textures", array(layer.textures(), JSString::valueOf));
        result.set("materials", dictionary(layer.materials(), JSString::valueOf));
        result.set("hidden", array(layer.hidden(), JSString::valueOf));
        result.set("unlit", JSBoolean.valueOf(layer.unlit()));
        result.set("light", JSNumber.valueOf(layer.light()));
        result.set("uv", Float32Array.fromJavaArray(layer.uv()));
        result.set("colors", dictionary(layer.colors(), Browser::tint));
        return result;
    }

    private static JSObject tint(RenderEvaluation.Tint tint) {
        JSMapLike<JSObject> result = JSObjects.createWithoutProto();
        if (tint.red() != null) result.set("red", JSNumber.valueOf(tint.red()));
        if (tint.green() != null) result.set("green", JSNumber.valueOf(tint.green()));
        if (tint.blue() != null) result.set("blue", JSNumber.valueOf(tint.blue()));
        if (tint.alpha() != null) result.set("alpha", JSNumber.valueOf(tint.alpha()));
        return result;
    }

    private static JSObject effect(Viewer.Effect effect) {
        JSMapLike<JSObject> result = JSObjects.createWithoutProto();
        result.set("kind", JSString.valueOf(effect.kind()));
        result.set("id", JSString.valueOf(effect.id()));
        result.set("locator", JSString.valueOf(effect.locator() == null ? "" : effect.locator()));
        result.set("attached", JSBoolean.valueOf(effect.attached()));
        return result;
    }
}
