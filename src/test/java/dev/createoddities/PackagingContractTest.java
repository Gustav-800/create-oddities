package dev.createoddities;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class PackagingContractTest {
    private static final Path ROOT = Path.of("").toAbsolutePath();

    @Test
    void modVersionHasSingleSource() throws IOException {
        String gradleProperties = Files.readString(ROOT.resolve("gradle.properties"), StandardCharsets.UTF_8);
        String modsToml = Files.readString(ROOT.resolve("src/main/resources/META-INF/neoforge.mods.toml"), StandardCharsets.UTF_8);
        String buildScript = Files.readString(ROOT.resolve("build.ps1"), StandardCharsets.UTF_8);

        assertTrue(gradleProperties.contains("mod_version="));
        assertTrue(modsToml.contains("version = \"${file.jarVersion}\""));
        assertTrue(buildScript.contains("$modVersion"));
        assertFalse(modsToml.contains("version = \"0.2."));
    }

    @Test
    void everyMixinConfigIsDeclared() throws IOException {
        String modsToml = Files.readString(ROOT.resolve("src/main/resources/META-INF/neoforge.mods.toml"), StandardCharsets.UTF_8);
        Matcher matcher = Pattern.compile("config = \"([^\"]+)\"").matcher(modsToml);
        int configs = 0;
        while (matcher.find()) {
            configs++;
            assertTrue(Files.isRegularFile(ROOT.resolve("src/main/resources").resolve(matcher.group(1))),
                    matcher.group(1));
        }
        assertTrue(configs > 0);
    }

    @Test
    void fenceEncasedShaftResourcesExist() {
        assertTrue(Files.isRegularFile(ROOT.resolve(
                "build/classes/java/main/dev/createoddities/content/fence/FenceEncasedShaftBlock.class")));
        assertTrue(Files.isRegularFile(ROOT.resolve(
                "src/main/resources/assets/create_oddities/blockstates/fence_encased_shaft.json")));
        assertTrue(Files.isRegularFile(ROOT.resolve(
                "src/main/resources/assets/create_oddities/models/block/fence_encased_shaft.json")));
        assertTrue(Files.isRegularFile(ROOT.resolve(
                "src/main/resources/data/minecraft/tags/block/fences.json")));
        assertTrue(Files.isRegularFile(ROOT.resolve(
                "src/main/resources/data/minecraft/tags/block/walls.json")));
    }

    @Test
    void declaredMixinClassesExist() throws IOException {
        for (String config : new String[]{
                "create_oddities.mixins.json",
                "create_oddities.aeronautics.mixins.json",
                "create_oddities.config.mixins.json",
                "create_oddities.cable.mixins.json"
        }) {
            String json = Files.readString(ROOT.resolve("src/main/resources").resolve(config), StandardCharsets.UTF_8);
            Matcher packageMatcher = Pattern.compile("\"package\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
            assertTrue(packageMatcher.find(), config + " package");
            String packagePath = packageMatcher.group(1).replace('.', '/') + "/";
            Matcher matcher = Pattern.compile("\"([A-Za-z0-9_$]+Mixin)\"").matcher(json);
            while (matcher.find()) {
                String classFile = "build/classes/java/main/" + packagePath + matcher.group(1) + ".class";
                assertTrue(Files.isRegularFile(ROOT.resolve(classFile)), classFile);
            }
        }
    }
}
