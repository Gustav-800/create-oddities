package dev.createoddities;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class LongTrainTrackContractTest {
    private static final Path RESOURCES = Path.of("src/main/resources").toAbsolutePath();

    @Test
    void eightDirectionModelsAndBlockstateExist() throws IOException {
        Path modelDir = RESOURCES.resolve("assets/create_oddities/models/block");
        Path blockstate = RESOURCES.resolve("assets/create_oddities/blockstates/long_train_track.json");
        String json = Files.readString(blockstate, StandardCharsets.UTF_8);

        for (int direction = 0; direction < 8; direction++) {
            assertTrue(Files.isRegularFile(modelDir.resolve("long_train_track_" + direction + ".json")));
            assertTrue(Files.isRegularFile(modelDir.resolve("long_train_track_" + direction + ".obj")));
            assertTrue(json.contains("create_oddities:block/long_train_track_" + direction));
        }
        assertTrue(json.contains("long_direction"));
        assertFalse(Files.exists(modelDir.resolve("long_train_track.obj")));
        assertFalse(Files.exists(modelDir.resolve("long_train_track.json")));
        assertTrue(Files.isRegularFile(modelDir.resolve("long_train_track.mtl")));
    }

    @Test
    void itemRecipeAndTranslationsArePresent() throws IOException {
        String itemModel = Files.readString(
                RESOURCES.resolve("assets/create_oddities/models/item/long_train_track.json"),
                StandardCharsets.UTF_8);
        String recipe = Files.readString(
                RESOURCES.resolve("data/create_oddities/recipe/long_train_track.json"),
                StandardCharsets.UTF_8);
        String en = Files.readString(RESOURCES.resolve("assets/create_oddities/lang/en_us.json"),
                StandardCharsets.UTF_8);
        String zh = Files.readString(RESOURCES.resolve("assets/create_oddities/lang/zh_cn.json"),
                StandardCharsets.UTF_8);

        assertTrue(itemModel.contains("\"layer0\": \"create:item/track\""));
        assertTrue(recipe.contains("\"item\": \"create:track\""));
        assertTrue(recipe.contains("\"id\": \"create_oddities:long_train_track\""));
        assertTrue(recipe.contains("\"count\": 1"));
        assertTrue(en.contains("\"block.create_oddities.long_train_track\": \"Long Train Track\""));
        assertTrue(zh.contains("\"block.create_oddities.long_train_track\": \"长列车轨道\""));
    }

    @Test
    void survivalRemovalAndToolsAreConfigured() throws IOException {
        String loot = Files.readString(
                RESOURCES.resolve("data/create_oddities/loot_table/blocks/long_train_track.json"),
                StandardCharsets.UTF_8);
        String pickaxeTag = Files.readString(
                RESOURCES.resolve("data/minecraft/tags/block/mineable/pickaxe.json"),
                StandardCharsets.UTF_8);

        assertTrue(loot.contains("\"name\": \"create_oddities:long_train_track\""));
        assertTrue(loot.contains("minecraft:survives_explosion"));
        assertTrue(pickaxeTag.contains("create_oddities:long_train_track"));
    }

    @Test
    void longTrackMixinsAreDeclaredAndCompiled() throws IOException {
        String mixinConfig = Files.readString(
                RESOURCES.resolve("create_oddities.mixins.json"), StandardCharsets.UTF_8);
        for (String mixin : new String[]{
                "LongTrainTrackOutlineMixin",
                "LongTrainTrackPlacementMixin",
                "TrackNodeLocationMixin"
        }) {
            assertTrue(mixinConfig.contains("\"" + mixin + "\""));
            assertTrue(Files.isRegularFile(Path.of(
                    "build/classes/java/main/dev/createoddities/mixin/" + mixin + ".class")));
        }
        assertTrue(Files.isRegularFile(Path.of(
                "build/classes/java/main/dev/createoddities/content/track/LongTrainTrackBlock.class")));
    }
}
