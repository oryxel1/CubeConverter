# CubeConverter
A library for reading and converting minecraft model for Java/Bedrock edition.

> [!NOTE]
> This is the official successor to [Oryxel/CubeConverter](https://github.com/Oryxel/CubeConverter).
> Oryxel transferred ownership and maintenance of CubeConverter to [AlexProgrammerDE](https://github.com/AlexProgrammerDE).

## License

CubeConverter is available under the [MIT License](LICENSE). Third-party code and sample assets retain their own licenses.
CubeConverter Studio includes the applicable license files in each example pack.

## Browser demo

Open [CubeConverter Studio](https://cubeconverter.pistonmaster.net) and select **Load sample stack** to try two resource packs.
Change the pack order, select a subpack and compare translations. Inspect textures, animation controllers, particles, sounds, biomes, JSON UI and skins.
Use MoLang to compare expressions across engine versions. Use Conversion to compare a model with its Java export.
The studio reads files in your browser. The browser uses its own image and audio decoders alongside CubeConverter. Encrypted archives require the Java API.

Choose from 15 animated examples, including [Frost Moose](https://cubeconverter.pistonmaster.net/?example=frost_moose) from Microsoft and the [Mythril Bronze Bow](https://cubeconverter.pistonmaster.net/?example=bow) from Wheel of Creation. Share its URL or download the geometry and resource pack. You can also drop your own geometry, PNG and animation files onto the viewport.

Use JDK 21 to run Gradle and Bun to build the site. Gradle uses JDK 25 for the viewer.
TeaVM compiles CubeConverter and the MoLang interpreter to JavaScript. Vite bundles the generated module with the site.

```sh
./gradlew :demo:browser
cd demo
bun install --frozen-lockfile
bun run dev
```

Open the local URL in a WebGL 2 browser. The viewer can fetch missing vanilla animations and controllers from Mojang.
Pack files stay in the tab. Only open trusted packs. The guide below the viewer describes the preview limits.

Run `bun run build` in `demo` to produce a static site in `dist`. Serve that directory over HTTP.
For the browser test, run `bunx playwright install chromium` and `bun run test` after the build.
Run `./gradlew :demo:browser` again from the repository root after changing Java code.

## Dependencies

Both artifacts use the same source and tests. Select one artifact for your application.
Replace `<version>` with a release tag or commit from this repository.

```groovy
repositories {
    mavenCentral()
    maven { url = 'https://jitpack.io' }
}

// Standard Gson types (com.google.gson).
implementation 'com.github.AlexProgrammerDE.CubeConverter:cubeconverter:<version>'
```

For ViaVersion Gson types (`com.viaversion.viaversion.libs.gson`), use this dependency instead:

```groovy
repositories {
    mavenCentral()
    maven { url = 'https://jitpack.io' }
    maven { url = 'https://repo.viaversion.com' }
}

implementation 'com.github.AlexProgrammerDE.CubeConverter:vv-json:<version>'
```

Starting with 1.4.1, `vv-json` uses ViaVersion Common only at compile time and in tests.
Declare `viaversion-common` in your project to compile against its Gson types.
If your host supplies ViaVersion at runtime, use `compileOnly`. Otherwise, use `implementation`.
Keep transitive dependencies enabled on `vv-json` so Gradle includes JOML.

Use the named artifact. The JitPack repository dependency (`com.github.AlexProgrammerDE:CubeConverter:<version>`) can include both modules.
The two artifacts define the same CubeConverter classes and cannot share a classpath.
Existing dependencies pinned to commits on the `vv-json` branch remain valid.

### Optional pack libraries

Add `pack-io` alongside `cubeconverter` or `vv-pack-io` alongside `vv-json` at the same version.
Open ZIP or `.mcpack` bytes with `BedrockPackIO.open(bytes)` in a try-with-resources block.
For encrypted packs, supply the content key and expected content ID to `open(bytes, key, contentId)`.
Use `selectOrBase(folder)` to read the selected files. Write the view to export that selection,
or pass `view.source()` to `BedrockPackIO.write` to preserve the other variants.
For untrusted archives, `PackArchive(bytes, maxExpandedBytes)` checks declared sizes before reading entries.
Call `materialize()` to validate all entries before accepting the archive.

Use `DirectoryFiles` for unpacked files. Pass the layers to `PackResources` in order of increasing priority.
Call `terrainTextures().find(name)` to inspect the winning tile, its pack, path and format version.
Use `textureSets().get("textures/blocks/stone")` to read a material definition without loading images.
Call `textureSet("textures/blocks/stone")` to resolve its images in the pack that supplied the definition.
Use `environment(biome)` to resolve atmosphere, lighting, water and color grading references.
Look up a biome music name with `musicDefinitions().get(name)` to read the event and delays.

Use `animations().bind(actor)` to resolve clip and controller aliases. Call `resolve(alias, false)` on the
graph for each animation root you need. The host owns playback state, queries and rendering.

For older packs, use the layer that supplied the expression. For example, take the layer from
`animations().clips().find(id).orElseThrow().source().layer()`. Pass its `minimumEngineVersion()` to
`MoLangParser.Rules.forPack` and construct one `MoLangEngine.CompiledExpressions` per rule set.
The no-argument constructor uses modern precedence. The numeric version on an authored
`Expression.Script` is separate from the pack version and survives a JSON round trip.

Add `image-io` to either distribution on a JVM with `java.desktop`. Supply a pixel limit to `PackImage`.
Call `PackImage.materialImages(resolved, maxPixels)` to decode and validate the images of a texture set.
Call `image()` to decode a PNG, JPEG or TGA, or `png(false)` to pass through an existing PNG.

Use `json-ui` or `vv-json-ui` for JSON UI declarations. Read the paths from `UiDefinitions.paths`,
then add the documents in load order. Call `templates().resolve("namespace.control")` to get an editable
copy with inheritance and modifications applied. Use `UiBindings` to resolve variables and collection bindings and `UiExpressions`
to evaluate conditions. Your application supplies values and renders the result.

### Modules

For the existing conversion API, keep one distribution dependency. Each distribution includes all six runtime modules.
If you use individual modules instead, omit both distributions to avoid duplicate classes.

| Module | Use |
| --- | --- |
| `core` | Directions, primitive types and matrix decomposition |
| `geometry` | Mesh extrusion, model fitting and pose transforms |
| `molang-api` | Expression values and host evaluator interfaces |
| `animation` | Keyframes, sampling, animation graphs and playback |
| `render` | Render arrays, material inheritance, bone patterns and surface rules |
| `resources` | Pack order, file overrides and entity version selection |

These modules use neither Gson nor ViaVersion. The optional `molang` interpreter runs on Java 17.
The optional `molang-modern` compiler requires Java 25. Neither distribution includes an engine.

For standard Gson, `model-json` provides the existing JSON-backed geometry types.
Use `java-export` to convert an `ExportGeometry` to an item or block without a Bedrock parser.
Use `bedrock-json` for Bedrock parsing, resource documents and the existing model conversion methods.
It depends on `java-export` because `BedrockGeometryModel.toJavaItemModel` returns a Java model.

Run `./gradlew build publishToMavenLocal` to test and install the modules locally.
The build compiles each shared runtime module once. It generates ViaVersion sources from the three JSON modules.
Edit the original module sources and the distribution tests in `src/test/java`.
Both distribution test suites run against packaged JARs.

## Migrate to 2.0

Replace the Java package prefix `org.cube.converter` with `net.pistonmaster.cubeconverter`.
Keep your current Gson distribution. Recompile all consumers together.

```java
var geometry = BedrockGeometryParser.parse(json).get(0);
var item = geometry.toJavaItemModel("example:item/actor", ItemExportOptions.MODERN);
JsonObject model = item.toJson();
float scale = item.scale();
```

- Replace `GeneralModel`, `Parent`, `Position2V` and `Position3V` with `Model`, `Bone`, `Vec2` and `Vec3`.
- Use `bones()`, `textureSize()` and `identifier()` on geometry models. Use `toJson()` in place of `compile()`.
- Create Java items with `JavaItemModel.withTexture` or `withTextures`. Geometry and item models remain editable.
- Use `BedrockActorData` for code that accepts both entities and attachables.
  Read aliases through `actor.resources().textures()` and scripts through `actor.scripts().preAnimation()`.
- Use `BedrockEntityData.builder(id)`, `BedrockAttachableData.builder(id)` and `BedrockRenderController.builder(id)` to construct definitions.
  Use `BedrockActorData.Scripts.EMPTY` for an actor without scripts. Builders copy collections on construction.
  Add materials with `material(pattern, expression)`. Read `materialAssignments()` in order to preserve repeated patterns.

### Choose an export target

Use `ItemExporter.exportItem` and `ModelFit` in place of `FormatConverter.geometryToItemModel` and `FormatConverter.Fitting`.
`ItemExportOptions.MODERN` preserves multi-axis rotations for Java 1.21.11 and later.
For older formats, construct `ItemExportOptions` with a `JavaModelTarget` and a `RotationFallback`.

| Previous rotation mode | Target | Fallback |
| --- | --- | --- |
| `PRE_1_21_6` | `PRE_1_21_6` | `CLAMP` |
| `HACKY_PRE_1_21_6` | `PRE_1_21_6` | `APPROXIMATE` |
| `POST_1_21_6` | `V1_21_6` | `CLAMP` |
| `HACKY_POST_1_21_6` | `V1_21_6` | `APPROXIMATE` |

Call `ItemExporter.exportWithDiagnostics(textures, geometry, options, ModelFit.JAVA_ITEM)` to inspect conversion changes.
The result includes the model and reports adjusted rotations, scaling, missing parents, missing sprites and unbound face textures.

### Check API compatibility

Put the previous 2.x release JARs in one directory as `cubeconverter.jar`, `vv-json.jar`, `molang.jar` and `molang-modern.jar`.
Run `./gradlew check -PapiBaseline=/path/to/jars` to check source and binary compatibility with japicmp.
Without a baseline, Gradle runs the regular tests only.

### Offset to correct position
- If you put the model on item display it can be in the wrong position, you can fix this by add extra (scale * 0.5F) to the y position. That should do the trick.

Feel free to write a wiki for this project if you want (~~**PLEASE.**~~)

## Useful resources
CubeConverter would not have been possible without the following projects:
- [Blockbench](https://github.com/JannisX11/blockbench/): Used for debugging/testing models, helped with figure out converting, **DIRECT CODE IMPLEMENT FOR** [UV MAPPING](https://github.com/Oryxel/CubeConverter/blob/main/src/main/java/org/oryxel/cube/util/UVUtil.java). 
