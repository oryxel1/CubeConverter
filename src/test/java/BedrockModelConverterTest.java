import net.pistonmaster.cubeconverter.converter.ItemExportOptions;
import net.pistonmaster.cubeconverter.model.impl.bedrock.BedrockGeometryModel;
import net.pistonmaster.cubeconverter.model.impl.java.JavaItemModel;
import net.pistonmaster.cubeconverter.parser.bedrock.geometry.BedrockGeometryParser;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.stream.Stream;

public class BedrockModelConverterTest {
    public static void main(String[] args) {
        if (args.length < 1) {
            return;
        }

        if (!args[0].endsWith("\\") && !args[0].endsWith("/")) {
            args[0] = args[0] + "\\";
        }

        final File dir = new File("test");
        if (!dir.exists() || !dir.isDirectory()) {
            dir.mkdirs();
        }

        final Path testPath = Paths.get(args[0]);

        try (final Stream<Path> stream = Files.walk(testPath)) {
            List<File> files = stream.filter(Files::isRegularFile).map(Path::toFile).toList();

            for (final File file : files) {
                String path = file.getAbsolutePath().replace(args[0].replace("/", "\\"), "");

                if (path.startsWith("entity\\") || !path.toLowerCase().endsWith(".json")) {
                    continue;
                }

                final String content = new String(Files.readAllBytes(file.toPath()));

                if (path.startsWith("models\\entity") || path.startsWith("\\models\\entity")) {
                    List<BedrockGeometryModel> geometries = BedrockGeometryParser.parse(content);
                    if (geometries.isEmpty()) {
                        continue;
                    }

                    int i = 0;
                    for (final BedrockGeometryModel geometry : geometries) {
                        final JavaItemModel model = geometry.toJavaItemModel("test", ItemExportOptions.MODERN);

                        final String json = model.toJson().toString();
                        File newPath = new File("test\\" + file.getName().replace(".json", "") + file.getAbsolutePath().hashCode() + "_" + i + ".json");

                        System.out.println(file.getAbsolutePath());
                        System.out.println(newPath.getAbsolutePath());

                        if (!newPath.exists()) {
                            newPath.createNewFile();
                        }

                        try (final FileWriter writer = new FileWriter(newPath)) {
                            writer.write(json);
                        }

                        i++;
                    }
                }
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }
}
