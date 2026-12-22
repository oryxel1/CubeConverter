package net.pistonmaster.cubeconverter.model.impl.bedrock;

import lombok.Getter;
import lombok.experimental.Accessors;
import lombok.Setter;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.model.element.Cube;
import net.pistonmaster.cubeconverter.model.element.ItemDisplayTransform;
import net.pistonmaster.cubeconverter.model.element.Bone;
import net.pistonmaster.cubeconverter.converter.ExportGeometry;
import net.pistonmaster.cubeconverter.converter.ItemExporter;
import net.pistonmaster.cubeconverter.converter.ItemExportOptions;
import net.pistonmaster.cubeconverter.model.Model;
import net.pistonmaster.cubeconverter.model.impl.java.JavaItemModel;
import net.pistonmaster.cubeconverter.parser.bedrock.geometry.BedrockGeometryParser;
import net.pistonmaster.cubeconverter.util.GsonUtil;
import net.pistonmaster.cubeconverter.util.element.Direction;
import net.pistonmaster.cubeconverter.util.element.Vec2;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.IntBinaryOperator;

@Getter
@Accessors(fluent = true)
public final class BedrockGeometryModel extends Model implements ExportGeometry {
    /** Optional sprite data for Java export. Alpha takes (x, y) and returns 0 through 255. */
    public record Sprite(int width, int height, IntBinaryOperator alpha) implements ExportGeometry.Sprite {
        public Sprite {
            if (width <= 0 || height <= 0 || alpha == null) throw new IllegalArgumentException("Invalid sprite");
        }
    }

    /** Keyed by the texture name in texture_meshes. Missing sprites use two cutout faces. */
    private final Map<String, Sprite> textureMeshSprites = new LinkedHashMap<>();
    private final String identifier;
    private final JsonObject visibleBounds = new JsonObject();
    @Setter
    private String cape;
    private final Map<String, ItemDisplayTransform> itemDisplayTransforms = new LinkedHashMap<>();

    public BedrockGeometryModel(final String identifier, final Vec2 textureSize) {
        super(textureSize);
        this.identifier = identifier;
    }

    @Override
    public JsonObject toJson() {
        final JsonObject description = visibleBounds.deepCopy();
        description.addProperty("identifier", identifier);
        description.addProperty("texture_width", textureSize.getX());
        description.addProperty("texture_height", textureSize.getY());
        final JsonObject geometry = new JsonObject();
        geometry.add("description", description);
        if (cape != null) geometry.addProperty("cape", cape);
        if (!itemDisplayTransforms.isEmpty()) {
            final JsonObject display = new JsonObject();
            itemDisplayTransforms.forEach((key, transform) -> display.add(key, transform.toBedrock()));
            geometry.add("item_display_transforms", display);
        }
        final JsonArray bones = new JsonArray();
        for (Bone parent : this.bones) {
            final JsonObject bone = parent.getGeometry().toJson();
            bone.addProperty("name", parent.getName());
            if (parent.getParent() != null && !parent.getParent().isEmpty()) bone.addProperty("parent", parent.getParent());
            bone.add("pivot", parent.getPivot().toJson());
            bone.add("rotation", parent.getRotation().toJson());
            final JsonArray cubes = new JsonArray();
            for (Cube cube : parent.getCubes().values()) cubes.add(compileCube(cube));
            if (!cubes.isEmpty()) bone.add("cubes", cubes);
            bones.add(bone);
        }
        geometry.add("bones", bones);
        final JsonArray models = new JsonArray();
        models.add(geometry);
        final JsonObject result = new JsonObject();
        result.addProperty("format_version", itemDisplayTransforms.isEmpty() ? "1.21.0" : "1.21.20");
        result.add("minecraft:geometry", models);
        return result;
    }

    private static JsonObject compileCube(final Cube cube) {
        final JsonObject element = new JsonObject();
        element.add("origin", cube.getPosition().toJson());
        element.add("size", cube.getSize().toJson());
        element.add("rotation", cube.getRotation().toJson());
        element.add("pivot", cube.getPivot().toJson());
        element.addProperty("inflate", cube.getInflate());
        element.addProperty("mirror", cube.isMirror());
        final var layout = cube.getUvMap();
        // Preserve the box layout so a second export does not mirror expanded faces again.
        final Vec2 origin = layout.boxOrigin();
        if (origin != null) {
            element.add("uv", origin.toJson());
            return element;
        }
        final var map = layout.authoredFaces();
        final JsonObject faces = new JsonObject();
        map.getUvMap().forEach((side, uv) -> {
            if (uv == null) return;
            final JsonObject face = new JsonObject();
            face.add("uv", new Vec2(uv[0], uv[1]).toJson());
            face.add("uv_size", new Vec2(uv[2] - uv[0], uv[3] - uv[1]).toJson());
            if (map.getUvRotation().containsKey(side)) face.addProperty("uv_rotation", map.getUvRotation().get(side));
            if (map.getMaterialInstances().containsKey(side)) face.addProperty("material_instance", map.getMaterialInstances().get(side));
            faces.add(side.name().toLowerCase(Locale.ROOT), face);
        });
        element.add("uv", faces);
        return element;
    }

    public JavaItemModel toJavaItemModel(Map<Direction, String> textureMap, ItemExportOptions options) {
        return ItemExporter.exportItem(textureMap, this, options);
    }

    public JavaItemModel toJavaItemModel(String texture, ItemExportOptions options) {
        return ItemExporter.exportItem(texture, this, options);
    }

    public List<JavaItemModel> toJavaMultiItemModel(String texture) {
        return ItemExporter.exportItems(texture, this);
    }

    public static List<BedrockGeometryModel> fromJson(String json) {
        return fromJson(GsonUtil.getGson().fromJson(json.trim(), JsonObject.class));
    }

    public static List<BedrockGeometryModel> fromJson(JsonObject object) {
        return BedrockGeometryParser.parse(object);
    }
}