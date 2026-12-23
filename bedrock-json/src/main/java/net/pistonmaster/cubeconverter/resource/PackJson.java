package net.pistonmaster.cubeconverter.resource;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.Strictness;
import net.pistonmaster.cubeconverter.util.GsonUtil;

/** Allow comments through the end of the document while still rejecting a second root. */
public final class PackJson {
    private static final Gson JSON = GsonUtil.getGson().newBuilder().setStrictness(Strictness.LENIENT).create();

    private PackJson() {}

    public static JsonObject object(String text) {
        return JSON.fromJson(text.trim(), JsonObject.class);
    }

    static JsonArray array(String text) {
        return JSON.fromJson(text.trim(), JsonArray.class);
    }
}
