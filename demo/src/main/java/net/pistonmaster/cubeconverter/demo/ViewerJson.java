package net.pistonmaster.cubeconverter.demo;

import net.pistonmaster.cubeconverter.codec.JsonCodec;
import net.pistonmaster.cubeconverter.codec.JsonEncoder;
import net.pistonmaster.cubeconverter.converter.BlockExporter;
import net.pistonmaster.cubeconverter.data.bedrock.BedrockEntityOptions;
import net.pistonmaster.cubeconverter.model.element.BoneGeometry;
import net.pistonmaster.cubeconverter.model.element.GeometryBounds;
import net.pistonmaster.cubeconverter.model.element.ItemDisplayTransform;
import net.pistonmaster.cubeconverter.resource.ActorMaterials;
import net.pistonmaster.cubeconverter.util.element.Direction;
import net.pistonmaster.cubeconverter.util.element.Vec2;
import net.pistonmaster.cubeconverter.util.element.Vec3;
import net.pistonmaster.cubeconverter.util.minecraft.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Arrays;
import java.util.Map;

import static net.pistonmaster.cubeconverter.codec.JsonCodecs.BOOLEAN;
import static net.pistonmaster.cubeconverter.codec.JsonCodecs.FLOAT;
import static net.pistonmaster.cubeconverter.codec.JsonCodecs.INT;
import static net.pistonmaster.cubeconverter.codec.JsonCodecs.JSON;
import static net.pistonmaster.cubeconverter.codec.JsonCodecs.STRING;

/** The studio's wire format. Keep member names stable even when TeaVM minifies Java fields. */
final class ViewerJson {
    private ViewerJson() {}

    record Sound(String name, float volume, float pitch) {}
    record File(int pack, String path, String source) {}

    static final JsonCodec<Sound> SOUND = JsonCodec.tuple(
            STRING, Sound::name, FLOAT, Sound::volume, FLOAT, Sound::pitch, Sound::new);
    static final JsonCodec<File> FILE = JsonCodec.tuple(
            INT, File::pack, STRING, File::path, STRING, File::source, File::new);

    private static final JsonEncoder<Float[]> UV = FLOAT.elements().contramap(Arrays::asList);
    private static final JsonEncoder<Map<Direction, String>> MATERIALS = STRING.keyed(Direction::name);

    private static final JsonEncoder<Vec2> SIZE = JsonEncoder.object(
            FLOAT.field("x", Vec2::getX),
            FLOAT.field("y", Vec2::getY));

    private static final JsonEncoder<Vec3> POINT = JsonEncoder.object(
            FLOAT.field("x", Vec3::getX),
            FLOAT.field("y", Vec3::getY),
            FLOAT.field("z", Vec3::getZ));

    private static final JsonEncoder<Vector3f> VECTOR = JsonEncoder.object(
            FLOAT.field("x", Vector3f::x),
            FLOAT.field("y", Vector3f::y),
            FLOAT.field("z", Vector3f::z));

    private static final JsonEncoder<Quaternionf> ROTATION = JsonEncoder.object(
            FLOAT.field("x", Quaternionf::x),
            FLOAT.field("y", Quaternionf::y),
            FLOAT.field("z", Quaternionf::z),
            FLOAT.field("w", Quaternionf::w));

    static final JsonEncoder<Transformation> TRANSFORM = JsonEncoder.object(
            VECTOR.field("translation", Transformation::translation),
            ROTATION.field("left", Transformation::left),
            VECTOR.field("scale", Transformation::scale),
            ROTATION.field("right", Transformation::right));

    private static final JsonEncoder<GeometryBounds> BOUNDS = JsonEncoder.object(
            FLOAT.field("minX", GeometryBounds::minX),
            FLOAT.field("minY", GeometryBounds::minY),
            FLOAT.field("minZ", GeometryBounds::minZ),
            FLOAT.field("maxX", GeometryBounds::maxX),
            FLOAT.field("maxY", GeometryBounds::maxY),
            FLOAT.field("maxZ", GeometryBounds::maxZ));

    private static final JsonEncoder<BoneGeometry.Vertex> VERTEX = JsonEncoder.object(
            POINT.field("position", BoneGeometry.Vertex::position),
            POINT.field("normal", BoneGeometry.Vertex::normal),
            FLOAT.field("u", BoneGeometry.Vertex::u),
            FLOAT.field("v", BoneGeometry.Vertex::v));

    private static final JsonEncoder<Viewer.Box> BOX = JsonEncoder.object(
            POINT.field("position", Viewer.Box::position),
            POINT.field("size", Viewer.Box::size),
            POINT.field("pivot", Viewer.Box::pivot),
            POINT.field("rotation", Viewer.Box::rotation),
            FLOAT.field("inflate", Viewer.Box::inflate),
            UV.keyed(Direction::name).field("faces", Viewer.Box::faces),
            FLOAT.keyed(Direction::name).field("turns", Viewer.Box::turns),
            BOOLEAN.field("boxUv", Viewer.Box::boxUv),
            MATERIALS.field("instances", Viewer.Box::instances));

    private static final JsonEncoder<Viewer.SceneBone> BONE = JsonEncoder.object(
            STRING.field("name", Viewer.SceneBone::name),
            STRING.optionalField("parent", Viewer.SceneBone::parent),
            POINT.field("pivot", Viewer.SceneBone::pivot),
            BOUNDS.optionalField("bounds", Viewer.SceneBone::bounds),
            BOX.elements().field("boxes", Viewer.SceneBone::boxes),
            VERTEX.elements().elements().field("polygons", Viewer.SceneBone::polygons));

    static final JsonEncoder<Viewer.Scene> SCENE = JsonEncoder.object(
            STRING.field("name", Viewer.Scene::name),
            SIZE.field("size", Viewer.Scene::size),
            JSON.field("bounds", Viewer.Scene::bounds),
            JSON.contramap(ItemDisplayTransform::toJava).map().field("display", Viewer.Scene::display),
            BONE.elements().field("bones", Viewer.Scene::bones));

    static final JsonEncoder<ActorMaterials.Effective> EFFECTIVE = JsonEncoder.object(
            STRING.optionalField("vertexShader", ActorMaterials.Effective::vertexShader),
            STRING.optionalField("fragmentShader", ActorMaterials.Effective::fragmentShader),
            STRING.optionalField("depthFunction", ActorMaterials.Effective::depthFunction),
            STRING.elements().field("defines", ActorMaterials.Effective::defines),
            STRING.elements().field("states", ActorMaterials.Effective::states),
            STRING.optionalField("blendSource", ActorMaterials.Effective::blendSource),
            STRING.optionalField("blendDestination", ActorMaterials.Effective::blendDestination),
            BOOLEAN.field("verifiedFields", ActorMaterials.Effective::verifiedFields));

    private static final JsonEncoder<BedrockEntityOptions.SpawnEgg> EGG = JsonEncoder.object(
            STRING.optionalField("baseColor", BedrockEntityOptions.SpawnEgg::baseColor),
            STRING.optionalField("overlayColor", BedrockEntityOptions.SpawnEgg::overlayColor),
            STRING.optionalField("texture", BedrockEntityOptions.SpawnEgg::texture),
            INT.optionalField("textureIndex", BedrockEntityOptions.SpawnEgg::textureIndex));

    static final JsonEncoder<BedrockEntityOptions> OPTIONS = JsonEncoder.object(
            STRING.map().field("itemBindings", BedrockEntityOptions::itemBindings),
            STRING.map().field("soundEffects", BedrockEntityOptions::soundEffects),
            STRING.map().field("particleEffects", BedrockEntityOptions::particleEffects),
            STRING.map().field("particleEmitters", BedrockEntityOptions::particleEmitters),
            BOOLEAN.optionalField("enableAttachables", BedrockEntityOptions::enableAttachables),
            BOOLEAN.optionalField("hideArmor", BedrockEntityOptions::hideArmor),
            BOOLEAN.optionalField("heldItemIgnoresLighting", BedrockEntityOptions::heldItemIgnoresLighting),
            STRING.optionalField("queryableGeometry", BedrockEntityOptions::queryableGeometry),
            JSON.optionalField("minEngineVersion", BedrockEntityOptions::minEngineVersion),
            EGG.optionalField("spawnEgg", BedrockEntityOptions::spawnEgg),
            FLOAT.field("heldItemScale", BedrockEntityOptions::heldItemScale));

    static final JsonEncoder<BlockExporter.Source> SOURCE = JsonEncoder.object(
            STRING.field("bone", BlockExporter.Source::bone),
            INT.field("cube", BlockExporter.Source::cube),
            MATERIALS.field("materials", BlockExporter.Source::materials));
}
