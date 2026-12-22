package net.pistonmaster.cubeconverter.demo;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ViewerTest {
    @Test
    void samplingUsesLiveQueriesAndKeepsTheOriginalExport() {
        var viewer = new Viewer("""
                {"format_version":"1.12.0","minecraft:geometry":[{
                  "description":{"identifier":"geometry.test","texture_width":16,"texture_height":16},
                  "bones":[{"name":"arm","pivot":[2,0,0],"cubes":[{"origin":[1,0,0],"size":[2,2,2],"uv":[0,0]}]}]
                }]}
                """, 0);
        String original = viewer.exportGeometry("geometry.test");
        viewer.animate("""
                {"bones":{"arm":{"position":[0,"q.anim_time * q.ground_speed",0],"scale":2}}}
                """);
        var pose = JsonParser.parseString(viewer.draw(1, 3, "{}")).getAsJsonObject()
                .getAsJsonObject("poses").getAsJsonArray("geometry.test").get(0).getAsJsonArray();
        assertEquals(-2, pose.get(12).getAsFloat());
        assertEquals(3, pose.get(13).getAsFloat());
        var next = JsonParser.parseString(viewer.draw(2, 4, "{}")).getAsJsonObject()
                .getAsJsonObject("poses").getAsJsonArray("geometry.test").get(0).getAsJsonArray();
        assertEquals(8, next.get(13).getAsFloat());
        assertEquals(original, viewer.exportGeometry("geometry.test"));
    }

    @Test
    void proceduralWalkUsesDistanceAndRotatesTheArmOutward() {
        var viewer = new Viewer("""
                {"format_version":"1.12.0","minecraft:geometry":[{
                  "description":{"identifier":"geometry.test","texture_width":16,"texture_height":16},
                  "bones":[{"name":"arm","pivot":[5,0,0],"cubes":[{"origin":[5,-2,0],"size":[1,2,1],"uv":[0,0]}]}]
                }]}
                """, 0);
        assertEquals(4, viewer.animate("""
                {"loop":true,"anim_time_update":"query.modified_distance_moved",
                 "bones":{"arm":{"rotation":[0,0,"-30 * query.anim_time"]}}}
                """));
        var pose = JsonParser.parseString(viewer.draw(1, 3, "{}")).getAsJsonObject()
                .getAsJsonObject("poses").getAsJsonArray("geometry.test").get(0).getAsJsonArray();
        // The hand starts two units below the pivot and ends two units to its right.
        float handX = 5 * pose.get(0).getAsFloat() - 2 * pose.get(4).getAsFloat() + pose.get(12).getAsFloat();
        assertEquals(7, handX, 0.001f);
    }

    @Test
    void aDependentPackOverridesItsBaseEvenWhenSelectedFirst() {
        String visible = Viewer.visible("""
                [{"manifest":{"header":{"uuid":"00000000-0000-0000-0000-000000000001","version":[1,0,0]},
                  "dependencies":[{"uuid":"00000000-0000-0000-0000-000000000002","version":[1,0,0]}]},
                  "paths":["skin.png"]},
                 {"manifest":{"header":{"uuid":"00000000-0000-0000-0000-000000000002","version":[1,0,0]}},
                  "paths":["skin.png","model.json"]}]
                """);
        assertEquals(JsonParser.parseString("[[1,\"model.json\"],[0,\"skin.png\"]]"), JsonParser.parseString(visible));
    }

    private Viewer actorViewer() {
        return new Viewer("""
                {"format_version":"1.12.0","minecraft:geometry":[{
                  "description":{"identifier":"geometry.test","texture_width":16,"texture_height":16},
                  "bones":[{"name":"arm","pivot":[0,0,0],"cubes":[{"origin":[0,0,0],"size":[1,2,1],"uv":[0,0]}]}]
                }]}
                """, 0);
    }

    private float height(Viewer viewer, float time, String inputs) {
        return JsonParser.parseString(viewer.draw(time, 1, inputs)).getAsJsonObject()
                .getAsJsonObject("poses").getAsJsonArray("geometry.test").get(0)
                .getAsJsonArray().get(13).getAsFloat();
    }

    @Test
    void nestedControllersBlendChildPosesAndResetScriptsOnRewind() {
        var viewer = actorViewer();
        viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:test",
                  "animations":{"root":"controller.animation.root","child":"controller.animation.child",
                    "idle":"animation.idle","hit":"animation.hit"},
                  "scripts":{"initialize":["v.base = 2;"],"pre_animation":["v.height = v.base + q.is_swimming;"],
                    "animate":["root"]}}}},
                 "versions":{"controller.animation.root":"1.10.0","controller.animation.child":"1.10.0"},
                 "controllers":{
                   "controller.animation.root":{"states":{"default":{"animations":[{"child":"0.5"}]}}},
                   "controller.animation.child":{"states":{
                     "default":{"animations":["idle"],"blend_transition":1,"transitions":[{"attack":"q.is_attacking"}]},
                     "attack":{"on_entry":["v.base = 10;"],"animations":["hit"]}}}},
                 "clips":{"animation.idle":{"loop":true,"bones":{"arm":{"position":[0,"v.height",0]}}},
                          "animation.hit":{"loop":true,"bones":{"arm":{"position":[0,"8 + q.anim_time",0]}}}}}
                """);
        String idle = "{\"is_swimming\":1,\"is_attacking\":0}";
        assertEquals(1.5f, height(viewer, 0, idle));
        assertEquals(2.75f, height(viewer, .5f, "{\"is_attacking\":1}"));
        assertEquals(4.25f, height(viewer, 1, idle));
        assertEquals(1.5f, height(viewer, 0, idle));
    }

    @Test
    void attachableScriptsControlClipWeightAndChargeInsteadOfElapsedTime() {
        var viewer = actorViewer();
        viewer.actor("""
                {"actor":{"minecraft:attachable":{"description":{"identifier":"demo:item",
                  "animations":{"use":"animation.use"},"scripts":{
                  "pre_animation":["v.charge_amount = q.main_hand_item_use_duration * 2;"],
                  "animate":[{"use":"q.is_using_item"}]}}}},
                 "versions":{},"controllers":{},"clips":{"animation.use":{"loop":true,
                   "bones":{"arm":{"position":[0,"v.charge_amount",0]}}}}}
                """);
        assertEquals(0, height(viewer, 1, "{}"));
        assertEquals(6, height(viewer, 1, "{\"is_using_item\":1,\"main_hand_item_use_duration\":3}"));
    }

    @Test
    void rejectControllerCyclesBeforeSampling() {
        var viewer = actorViewer();
        assertThrows(IllegalArgumentException.class, () -> viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:test",
                  "animations":{"self":"controller.animation.self"},"scripts":{"animate":["self"]}}}},
                 "versions":{},"controllers":{"controller.animation.self":{"states":{"default":{"animations":["self"]}}}},
                 "clips":{}}
                """));
    }

    @Test
    void renderLayersFollowScriptedArraysVisibilityMaterialsAndUv() {
        var viewer = actorViewer();
        viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:test",
                  "geometry":{"default":"geometry.test"},"textures":{"first":"skin","second":"armor"},
                  "materials":{"default":"glow"},"render_controllers":["controller.render.test"]}}},
                 "materials":[{"materials":{"base":{"defines":["EMISSIVE"]},"glow:base":{"+states":["Blending"]}}}],
                 "render_controllers":{"controller.render.test":{
                   "geometry":"Geometry.default","arrays":{"textures":{"Array.frames":["Texture.first","Texture.second"]}},
                   "textures":["Array.frames[query.variant]","Texture.first"],"materials":[{"*":"Material.default"}],
                   "part_visibility":[{"arm":"!q.is_sneaking"}],"uv_anim":{"offset":["q.life_time",0],"scale":[0.5,1]},
                   "color":{"r":"q.variant","a":0.5},"ignore_lighting":true,"light_color_multiplier":0.75}}}
                """);
        var frame = JsonParser.parseString(viewer.draw(.25f, 0, "{\"variant\":1,\"is_sneaking\":1}")).getAsJsonObject();
        var layer = frame.getAsJsonArray("layers").get(0).getAsJsonObject();
        assertEquals("geometry.test", layer.get("geometry").getAsString());
        assertEquals(JsonParser.parseString("[\"armor\",\"skin\"]"), layer.get("textures"));
        assertEquals("glow", layer.getAsJsonObject("materials").get("arm").getAsString());
        assertEquals("arm", layer.getAsJsonArray("hidden").get(0).getAsString());
        assertEquals(JsonParser.parseString("[0.25,0,0.5,1]"), layer.get("uv"));
        assertEquals(.75f, layer.get("light").getAsFloat());
        assertTrue(layer.get("unlit").getAsBoolean());
        assertEquals(.5f, layer.getAsJsonObject("colors").getAsJsonObject("color").get("alpha").getAsFloat());
        var material = JsonParser.parseString(viewer.materials()).getAsJsonObject().getAsJsonObject("glow");
        assertEquals("EMISSIVE", material.getAsJsonArray("defines").get(0).getAsString());
        assertEquals("Blending", material.getAsJsonArray("states").get(0).getAsString());
    }

    @Test
    void entityRelativeChildKeepsParentTranslationAndMovesItsLocator() throws Exception {
        var viewer = new Viewer("""
                {"format_version":"1.12.0","minecraft:geometry":[{"description":{"identifier":"geometry.test"},
                 "bones":[{"name":"root","pivot":[0,0,0]},{"name":"head","parent":"root","pivot":[2,0,0],
                 "locators":{"hat":{"offset":[2,1,0],"ignore_inherited_scale":true}}}]}]}
                """, 0);
        viewer.animate("""
                {"bones":{"root":{"rotation":[0,0,-90]},"head":{"relative_to":{"rotation":"entity"},"rotation":[0,0,0]}}}
                """);
        assertEquals(2, viewer.evaluate("q.get_default_bone_pivot('head', 0)", 0));
        var frame = JsonParser.parseString(viewer.draw(0, 0, "{}")).getAsJsonObject();
        var hat = frame.getAsJsonObject("locators").getAsJsonObject("geometry.test").getAsJsonArray("hat");
        assertEquals(0, hat.get(12).getAsFloat(), .001f);
        assertEquals(3, hat.get(13).getAsFloat(), .001f);
        assertEquals(1, hat.get(0).getAsFloat(), .001f);
    }

    @Test
    void proceduralTimelineUsesTheClipClockForBothEndsOfTheInterval() {
        var viewer = actorViewer();
        viewer.animate("""
                {"animation_length":2,"anim_time_update":"q.modified_distance_moved",
                 "sound_effects":{"1.0":{"effect":"step"}}}
                """);
        viewer.draw(0, 3, "{}");
        assertEquals(1, JsonParser.parseString(viewer.draw(.4f, 3, "{}")).getAsJsonObject().getAsJsonArray("effects").size());
        assertEquals(0, JsonParser.parseString(viewer.draw(.5f, 3, "{}")).getAsJsonObject().getAsJsonArray("effects").size());
    }

    @Test
    void timelineAndLocatorEffectsFireOncePerCrossingAndRestartOnRewind() throws Exception {
        var viewer = actorViewer();
        viewer.animate("""
                {"animation_length":1,"timeline":{"0.5":"v.hit = 7;"},
                 "sound_effects":{"0.5":{"effect":"click"}},
                 "particle_effects":{"0.5":{"effect":"spark","locator":"hand","pre_effect_script":"v.flash = 2;"}}}
                """);
        viewer.draw(0, 0, "{}");
        var frame = JsonParser.parseString(viewer.draw(.6f, 0, "{}")).getAsJsonObject();
        var effects = frame.getAsJsonArray("effects");
        assertEquals(2, effects.size());
        assertEquals("click", effects.get(0).getAsJsonObject().get("id").getAsString());
        assertEquals("hand", effects.get(1).getAsJsonObject().get("locator").getAsString());
        assertEquals(9, viewer.evaluate("v.hit + v.flash", .6f));
        assertEquals(0, JsonParser.parseString(viewer.draw(.6f, 0, "{}")).getAsJsonObject().getAsJsonArray("effects").size());
        viewer.draw(0, 0, "{}");
        assertEquals(2, JsonParser.parseString(viewer.draw(.7f, 0, "{}")).getAsJsonObject().getAsJsonArray("effects").size());
    }

    @Test
    void compatibleEntityInheritsAliasesAndGeometryAcrossPackFiles() {
        var result = JsonParser.parseString(Viewer.resolve("""
                {"actors":[[{"minecraft:client_entity":{"description":{"identifier":"demo:a","textures":{"skin":"base"}}}}],
                  [{"minecraft:client_entity":{"description":{"identifier":"demo:a","min_engine_version":"1.20.0",
                  "geometry":{"default":"geometry.child"}}}},
                  {"minecraft:client_entity":{"description":{"identifier":"demo:a","min_engine_version":"9.0.0",
                  "geometry":{"default":"geometry.future"}}}}]],
                 "files":[{"geometry.base":{"texturewidth":16,"textureheight":16,
                   "bones":[{"name":"body","pivot":[0,0,0]}]}},
                   {"geometry.child:geometry.base":{"bones":[{"name":"head","pivot":[0,1,0]}]}}]}
                """)).getAsJsonObject();
        var entity = result.getAsJsonArray("actors").get(0).getAsJsonObject()
                .getAsJsonObject("minecraft:client_entity").getAsJsonObject("description");
        assertEquals("base", entity.getAsJsonObject("textures").get("skin").getAsString());
        assertEquals("geometry.child", entity.getAsJsonObject("geometry").get("default").getAsString());
        assertEquals(2, result.getAsJsonObject("geometry").getAsJsonObject("geometry.child")
                .getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject().getAsJsonArray("bones").size());
    }

    @Test
    void standaloneClipsRespectDelaysWeightAndLoopMode() {
        var viewer = actorViewer();
        assertEquals(2, viewer.animate("""
                {"animation_length":1,"start_delay":0.5,"loop_delay":0.5,"loop":true,
                 "blend_weight":0.25,"bones":{"arm":{"position":[0,8,0]}}}
                """));
        assertEquals(0, height(viewer, .1f, "{}"));
        assertEquals(2, height(viewer, .75f, "{}"));
        assertEquals(0, height(viewer, 1.75f, "{}"));
        assertEquals(2, height(viewer, 2.1f, "{}"));
        viewer = actorViewer();
        viewer.animate("""
                {"animation_length":1,"bones":{"arm":{"position":[0,4,0]}}}
                """);
        assertEquals(0, height(viewer, 1.1f, "{}"));
        viewer = actorViewer();
        viewer.animate("""
                {"animation_length":1,"loop":"hold_on_last_frame","bones":{"arm":{"position":[0,"q.anim_time",0]}}}
                """);
        assertEquals(1, height(viewer, 1.1f, "{}"));
    }

    private static final String PART = """
            {"format_version":"1.12.0","minecraft:geometry":[{
              "description":{"identifier":"geometry.part","texture_width":16,"texture_height":16},
              "bones":[{"name":"arm","pivot":[3,0,0],"binding":"q.item_slot_to_bone_name(c.item_slot)",
              "cubes":[{"origin":[3,0,0],"size":[1,1,1],"uv":[0,0]}]}]}]}
            """;

    @Test
    void authoredSlotBindingAndSharedAtlasCompositionKeepTheParentPose() {
        var item = new Viewer(PART, 0);
        assertEquals("rightitem", item.itemBone("slot.weapon.mainhand", false));
        assertEquals("leftitem", item.itemBone("slot.weapon.offhand", false));
        var viewer = actorViewer();
        viewer.compose(PART, 0, "arm");
        viewer.animate("""
                {"bones":{"arm":{"position":[0,5,0]}}}
                """);
        var poses = JsonParser.parseString(viewer.draw(0, 0, "{}")).getAsJsonObject()
                .getAsJsonObject("poses").getAsJsonArray("geometry.test");
        assertEquals(5, poses.get(1).getAsJsonArray().get(13).getAsFloat());
        assertEquals(2, JsonParser.parseString(viewer.exportGeometry("geometry.test"))
                .getAsJsonObject().getAsJsonArray("elements").size());
        assertThrows(IllegalArgumentException.class, () -> actorViewer().compose(
                PART.replace("16", "32"), 0, "arm"));
    }

    @Test
    void equipmentConditionsUseCurrentQueriesAndKeepAuthoredPriority() {
        var item = new Viewer(PART, 0);
        item.actor("""
                {"actor":{"minecraft:attachable":{"description":{"identifier":"demo:tool",
                 "item":{"demo:active":"q.is_using_item","demo:idle":"1"}}}}}
                """);
        assertEquals("demo:idle", JsonParser.parseString(item.draw(0, 0, "{}")).getAsJsonObject().get("item").getAsString());
        var frame = JsonParser.parseString(item.draw(0, 0, "{\"is_using_item\":1}")).getAsJsonObject();
        assertEquals("demo:active", frame.get("item").getAsString());
        var host = actorViewer();
        host.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:host",
                 "held_item_scale":0.75,"held_item_ignores_lighting":true,
                 "scripts":{"hide_held_items":"q.is_sneaking"}}}}}
                """);
        var options = JsonParser.parseString(host.options()).getAsJsonObject();
        assertTrue(options.get("heldItemIgnoresLighting").getAsBoolean());
        assertEquals(.75f, options.get("heldItemScale").getAsFloat());
        var hidden = JsonParser.parseString(host.draw(0, 0, "{\"is_sneaking\":1}")).getAsJsonObject();
        assertTrue(hidden.get("hideItem").getAsBoolean());
    }

    @Test
    void geometryQueriesAndControllerBindingsFollowDifferentAliases() throws Exception {
        var viewer = actorViewer();
        viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:test",
                 "geometry":{"default":"geometry.test","alternate":"geometry.part"},
                 "queryable_geometry":"Geometry.alternate","textures":{"skin":"a","fur":"b"},
                 "render_controllers":["controller.render.test"]}}},
                 "render_controllers":{"controller.render.test":{
                   "arrays":{"geometries":{"Array.models":["Geometry.default","Geometry.alternate"]},
                             "textures":{"Array.skins":["Texture.skin","Texture.fur"]}},
                   "geometry":"Array.models[q.variant]","textures":["Array.skins[q.variant]"]}}}
                """);
        viewer.variant(PART, 0);
        assertEquals(3, viewer.evaluate("q.get_default_bone_pivot('arm',0)", 0));
        assertEquals(JsonParser.parseString("""
                {"geometry.test":["a"],"geometry.part":["b"]}
                """), JsonParser.parseString(viewer.bindings()));
    }

    @Test
    void parentSetupRunsOnTheHostBeforeAnimationAndClearsOnUnequip() {
        var host = actorViewer();
        host.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:host",
                 "animations":{"move":"animation.move"},"scripts":{"initialize":["v.grip = 0;"],"pre_animation":["v.height = v.grip + 1;"],"animate":["move"]}}}},
                 "clips":{"animation.move":{"loop":true,"bones":{"arm":{"position":[0,"v.height",0]}}}},
                 "controllers":{}}
                """);
        var item = new Viewer(PART, 0);
        item.actor("""
                {"actor":{"minecraft:attachable":{"description":{"identifier":"demo:tool",
                 "scripts":{"parent_setup":["v.grip = 2 * q.ground_speed;"]}}}}}
                """);
        assertEquals(1, height(host, 0, "{}"));
        host.equip(item.setup());
        assertEquals(3, height(host, 0, "{}"));
        assertEquals(3, height(host, 1, "{}"));
        host.equip("[]");
        assertEquals(1, height(host, 1, "{}"));
    }

    @Test
    void differentFilesOverrideByIdentifierAndKeepTheWinningControllerVersion() {
        var catalog = JsonParser.parseString(Viewer.resolve("""
                {"actors":[],"references":["animation.a","controller.animation.a","controller.render.a"],
                 "files":[{"format_version":"1.8.0","animation_controllers":{"controller.animation.a":{"initial_state":"old"}},
                   "animations":{"animation.a":{"animation_length":1}},
                   "render_controllers":{"controller.render.a":{"geometry":"Geometry.old"}}},
                 {"format_version":"1.20.0","animation_controllers":{"controller.animation.a":{"initial_state":"new"}},
                   "animations":{"animation.a":{"animation_length":2}},
                   "render_controllers":{"controller.render.a":{"geometry":"Geometry.new"}}}]}
                """)).getAsJsonObject();
        assertEquals("1.20.0", catalog.getAsJsonObject("versions").get("controller.animation.a").getAsString());
        assertEquals("new", catalog.getAsJsonObject("controllers").getAsJsonObject("controller.animation.a")
                .get("initial_state").getAsString());
        assertEquals(2, catalog.getAsJsonObject("clips").getAsJsonObject("animation.a").get("animation_length").getAsInt());
        assertEquals("Geometry.new", catalog.getAsJsonObject("render_controllers").getAsJsonObject("controller.render.a")
                .get("geometry").getAsString());
    }

    @Test
    void legacyLocatorKeepsItsOffsetButIgnoresModernRotation() {
        String bone = """
                {"name":"body","pivot":[2,1,0],"locators":{"grip":{"offset":[3,4,0],"rotation":[0,0,90]}}}
                """;
        var legacy = new Viewer("{\"geometry.test\":{\"bones\":[" + bone + "]}}", 0);
        var modern = new Viewer("""
                {"minecraft:geometry":[{"description":{"identifier":"geometry.test"},"bones":[%s]}]}
                """.formatted(bone), 0);
        for (var viewer : new Viewer[]{legacy, modern}) {
            var matrix = JsonParser.parseString(viewer.draw(0, 0, "{}")).getAsJsonObject()
                    .getAsJsonObject("locators").getAsJsonObject("geometry.test").getAsJsonArray("grip");
            assertEquals(3, matrix.get(12).getAsFloat());
            assertEquals(4, matrix.get(13).getAsFloat());
            assertEquals(viewer == legacy ? 1 : 0, matrix.get(0).getAsFloat(), .001f);
        }
    }

    @Test
    void textureMeshUsesUnsignedAlphaAtTheExtrusionThreshold() {
        var viewer = new Viewer("""
                {"minecraft:geometry":[{"description":{"identifier":"geometry.test","texture_width":4,"texture_height":1},
                 "bones":[{"name":"root","texture_meshes":["icon"]}]}]}
                """, 0);
        viewer.texture("icon", 4, 1, new String(new char[]{0, 1, 2, 255}));
        var boxes = JsonParser.parseString(viewer.scene()).getAsJsonObject()
                .getAsJsonArray("bones").get(0).getAsJsonObject().getAsJsonArray("boxes");
        assertEquals(2, boxes.size());
        assertEquals(2, boxes.get(0).getAsJsonObject().getAsJsonObject("position").get("x").getAsFloat());
    }

    @Test
    void blockExportKeepsFaceBindingsAndOriginalDimensionsWithoutItemTransforms() {
        var viewer = new Viewer("""
                {"minecraft:geometry":[{"description":{"identifier":"geometry.test","texture_width":16,"texture_height":16},
                 "item_display_transforms":{"gui":{"rotation":[0,0,90],"rotation_pivot":[1,0,0]}},
                 "bones":[{"name":"body","cubes":[{"origin":[0,-32,0],"size":[2,96,2],
                 "uv":{"north":{"uv":[0,0],"material_instance":"trim"}}}]}]}]}
                """, 0);
        var display = JsonParser.parseString(viewer.scene()).getAsJsonObject().getAsJsonObject("display");
        var shift = display.getAsJsonObject("gui").getAsJsonArray("translation");
        assertEquals(1, shift.get(0).getAsFloat(), .001f);
        assertEquals(-1, shift.get(1).getAsFloat(), .001f);
        var block = JsonParser.parseString(viewer.exportBlock("geometry.test")).getAsJsonObject();
        assertTrue(!block.has("display"));
        assertEquals("block/trim", block.getAsJsonObject("textures").get("material_trim").getAsString());
        var element = block.getAsJsonArray("elements").get(0).getAsJsonObject();
        assertEquals(96, element.getAsJsonArray("to").get(1).getAsFloat() - element.getAsJsonArray("from").get(1).getAsFloat());
        assertEquals("#material_trim", element.getAsJsonObject("faces").getAsJsonObject("north").get("texture").getAsString());
    }

    @Test
    void missingAndDecodedTextureMeshesShareTheExportersBindings() {
        var viewer = new Viewer("""
                {"minecraft:geometry":[{"description":{"identifier":"geometry.mesh","texture_width":4,"texture_height":2},
                  "bones":[{"name":"root","texture_meshes":["icon","foil"]}]}]}
                """, 0);
        viewer.texture("foil", 1, 1, "ÿ");
        var boxes = JsonParser.parseString(viewer.scene()).getAsJsonObject()
                .getAsJsonArray("bones").get(0).getAsJsonObject().getAsJsonArray("boxes");
        assertEquals(2, boxes.get(0).getAsJsonObject().getAsJsonObject("faces").size());
        assertEquals(6, boxes.get(1).getAsJsonObject().getAsJsonObject("faces").size());
        var item = JsonParser.parseString(viewer.exportGeometry("geometry.mesh")).getAsJsonObject();
        assertEquals("item/icon", item.getAsJsonObject("textures").get("material_icon").getAsString());
        assertEquals("#material_foil", item.getAsJsonArray("elements").get(1).getAsJsonObject()
                .getAsJsonObject("faces").getAsJsonObject("north").get("texture").getAsString());
        var sources = JsonParser.parseString(viewer.blockSources("geometry.mesh")).getAsJsonArray();
        assertEquals("icon", sources.get(0).getAsJsonObject().getAsJsonObject("materials").get("UP").getAsString());
        assertEquals("foil", sources.get(1).getAsJsonObject().getAsJsonObject("materials").get("WEST").getAsString());
    }

    @Test
    void customFitAndLegacyRotationAreIndependentOfTheDefaultExport() {
        var viewer = new Viewer("""
                {"minecraft:geometry":[{"description":{"identifier":"geometry.big","texture_width":16,"texture_height":16},
                  "bones":[{"name":"root","cubes":[{"origin":[0,0,0],"size":[2,64,3],"pivot":[0,0,0],
                  "rotation":[20,30,0],"uv":[0,0]}]}]}]}
                """, 0);
        var original = viewer.exportGeometry("geometry.big");
        var sizes = new String[]{"default", "unbounded", "{\"horizontal\":24,\"below\":16,\"above\":10}"};
        for (int i = 0; i < sizes.length; i++) {
            var item = JsonParser.parseString(viewer.exportItem("geometry.big", "POST_1_21_11", sizes[i])).getAsJsonObject();
            var element = item.getAsJsonArray("elements").get(0).getAsJsonObject();
            assertEquals(new float[]{32, 64, 10}[i], element.getAsJsonArray("to").get(1).getAsFloat(), .001);
            assertEquals(-30, element.getAsJsonObject("rotation").get("y").getAsFloat());
        }
        var legacy = JsonParser.parseString(viewer.exportItem("geometry.big", "PRE_1_21_6", "default")).getAsJsonObject();
        assertTrue(legacy.getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("rotation").has("axis"));
        assertEquals(original, viewer.exportGeometry("geometry.big"));
    }

    @Test
    void repeatedPartsKeepDistinctNamesAndPerElementTransforms() {
        var viewer = actorViewer();
        viewer.compose(PART, 0, "arm");
        viewer.compose(PART, 0, "part.arm");
        var bones = JsonParser.parseString(viewer.scene()).getAsJsonObject().getAsJsonArray("bones");
        assertEquals("part.arm", bones.get(2).getAsJsonObject().get("parent").getAsString());
        assertEquals("part2.arm", bones.get(2).getAsJsonObject().get("name").getAsString());
        var parts = JsonParser.parseString(viewer.exportParts("geometry.test")).getAsJsonArray();
        assertEquals(3, parts.size());
        for (var entry : parts) {
            assertEquals(1, entry.getAsJsonObject().getAsJsonObject("model").getAsJsonArray("elements").size());
            assertTrue(entry.getAsJsonObject().getAsJsonObject("transform").has("translation"));
        }
    }

    @Test
    void javaPreviewReflectsPivotsAndRetainsOriginalFacePropertiesOnExport() {
        var viewer = new Viewer("""
                {"name":"demo","studio:java":{"textures":{"top":"#all","all":"example:block/wood"},
                 "elements":[{"from":[2,3,4],"to":[6,7,8],"rotation":{"origin":[12,5,8],"axis":"y","angle":45},
                 "faces":{"up":{"texture":"#top","tintindex":2}}}]}}
                """, 0);
        var bone = JsonParser.parseString(viewer.scene()).getAsJsonObject().getAsJsonArray("bones").get(0).getAsJsonObject();
        var box = bone.getAsJsonArray("boxes").get(0).getAsJsonObject();
        assertEquals(-4, box.getAsJsonObject("pivot").get("x").getAsFloat());
        assertEquals(-45, box.getAsJsonObject("rotation").get("y").getAsFloat());
        assertEquals("example:block/wood", box.getAsJsonObject("instances").get("UP").getAsString());
        var exported = JsonParser.parseString(viewer.exportGeometry("demo")).getAsJsonObject()
                .getAsJsonArray("elements").get(0).getAsJsonObject();
        assertEquals(12, exported.getAsJsonObject("rotation").getAsJsonArray("origin").get(0).getAsFloat());
        var face = exported.getAsJsonObject("faces").getAsJsonObject("up");
        assertEquals("#top", face.get("texture").getAsString());
        assertEquals(2, face.get("tintindex").getAsInt());
    }
}
