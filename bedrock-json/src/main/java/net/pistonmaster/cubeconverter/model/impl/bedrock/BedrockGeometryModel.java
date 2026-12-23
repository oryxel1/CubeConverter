package net.pistonmaster.cubeconverter.model.impl.bedrock;

import com.google.gson.JsonObject;
import lombok.Getter;
import lombok.Setter;
import lombok.experimental.Accessors;
import net.pistonmaster.cubeconverter.codec.FormatVersion;
import net.pistonmaster.cubeconverter.codec.JsonEncoder;
import net.pistonmaster.cubeconverter.converter.ExportGeometry;
import net.pistonmaster.cubeconverter.converter.ItemExportOptions;
import net.pistonmaster.cubeconverter.converter.ItemExporter;
import net.pistonmaster.cubeconverter.model.Model;
import net.pistonmaster.cubeconverter.model.element.Bone;
import net.pistonmaster.cubeconverter.model.element.Cube;
import net.pistonmaster.cubeconverter.model.element.ItemDisplayTransform;
import net.pistonmaster.cubeconverter.model.impl.java.JavaItemModel;
import net.pistonmaster.cubeconverter.parser.bedrock.geometry.BedrockGeometryParser;
import net.pistonmaster.cubeconverter.util.element.Direction;
import net.pistonmaster.cubeconverter.util.element.UVMap;
import net.pistonmaster.cubeconverter.util.element.Vec2;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntBinaryOperator;

import static net.pistonmaster.cubeconverter.codec.GeometryCodecs.VEC3;
import static net.pistonmaster.cubeconverter.codec.JsonCodecs.BOOLEAN;
import static net.pistonmaster.cubeconverter.codec.JsonCodecs.FLOAT;
import static net.pistonmaster.cubeconverter.codec.JsonCodecs.JSON;
import static net.pistonmaster.cubeconverter.codec.JsonCodecs.STRING;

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
    private final FormatVersion sourceVersion;
    private static final FormatVersion MODERN = new FormatVersion(1, 12, 0);
    private static final FormatVersion BINDING = new FormatVersion(1, 16, 0);
    private static final FormatVersion FACE_ROTATION = new FormatVersion(1, 21, 0);
    private static final FormatVersion DISPLAY = new FormatVersion(1, 21, 20);
    private final JsonObject visibleBounds = new JsonObject();
    @Setter
    private String cape;
    private final Map<String, ItemDisplayTransform> itemDisplayTransforms = new LinkedHashMap<>();

    public BedrockGeometryModel(final String identifier, final Vec2 textureSize) {
        this(identifier, textureSize, null);
    }

    public BedrockGeometryModel(String identifier, Vec2 textureSize, FormatVersion sourceVersion) {
        super(textureSize);
        this.identifier = identifier;
        this.sourceVersion = sourceVersion;
    }

    // Legacy catalogs are flattened into modern geometry. Preserve newer authored versions on edits.
    private String outputVersion() {
        var version = sourceVersion == null || sourceVersion.compareTo(MODERN) < 0 ? FACE_ROTATION : sourceVersion;
        if (!itemDisplayTransforms.isEmpty() && version.compareTo(DISPLAY) < 0) return DISPLAY.toString();
        if (version.compareTo(FACE_ROTATION) < 0) {
            for (var bone : bones()) {
                if (version.compareTo(BINDING) < 0 && bone.getGeometry().binding() != null) version = BINDING;
                for (var cube : bone.getCubes().values()) {
                    if (!cube.getUvMap().getUvRotation().isEmpty()) return FACE_ROTATION.toString();
                }
            }
        }
        return version.toString();
    }

    private static final JsonEncoder<Cube> CUBE = JsonEncoder.object(
            VEC3.field("origin", Cube::getPosition),
            VEC3.field("size", Cube::getSize),
            VEC3.field("rotation", Cube::getRotation),
            VEC3.field("pivot", Cube::getPivot),
            FLOAT.field("inflate", Cube::getInflate),
            BOOLEAN.field("mirror", Cube::isMirror),
            UVMap.ENCODER.field("uv", Cube::getUvMap));

    private static final JsonEncoder<Bone> BONE = JsonEncoder.object(
            JSON.inline(bone -> bone.getGeometry().toJson()),
            STRING.field("name", Bone::getName),
            STRING.optionalField("parent", Bone::getParent).when(bone -> !"".equals(bone.getParent())),
            VEC3.field("pivot", Bone::getPivot),
            VEC3.field("rotation", Bone::getRotation),
            CUBE.elements().<Bone>field("cubes", bone -> bone.getCubes().values())
                    .omitIf(bone -> bone.getCubes().isEmpty()));

    private static final JsonEncoder<BedrockGeometryModel> DESCRIPTION = JsonEncoder.object(
            JSON.inline(model -> model.visibleBounds.deepCopy()),
            STRING.field("identifier", BedrockGeometryModel::identifier),
            FLOAT.field("texture_width", model -> model.textureSize.getX()),
            FLOAT.field("texture_height", model -> model.textureSize.getY()));

    private static final JsonEncoder<BedrockGeometryModel> GEOMETRY = JsonEncoder.object(
            DESCRIPTION.field("description", model -> model),
            STRING.optionalField("cape", BedrockGeometryModel::cape),
            ItemDisplayTransform.CODEC.map().defaultField("item_display_transforms",
                    BedrockGeometryModel::itemDisplayTransforms, Map.of()),
            BONE.elements().field("bones", BedrockGeometryModel::bones));

    private static final JsonEncoder<BedrockGeometryModel> DOCUMENT = JsonEncoder.object(
            STRING.field("format_version", BedrockGeometryModel::outputVersion),
            GEOMETRY.elements().field("minecraft:geometry", List::of));

    @Override
    public JsonObject toJson() {
        return DOCUMENT.encode(this).getAsJsonObject();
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
        return BedrockGeometryParser.parse(json);
    }

    public static List<BedrockGeometryModel> fromJson(JsonObject object) {
        return BedrockGeometryParser.parse(object);
    }
}