package com.cancan.jeichain;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.TagParser;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.loading.FMLPaths;

final class Goals {
    record Goal(StackKey key, int amount, String recipe) {}
    final List<Goal> list = new ArrayList<>();
    private final Path file = FMLPaths.CONFIGDIR.get().resolve("jeichain").resolve("goals.json");
    private final JsonArray unresolved = new JsonArray();

    void load() {
        list.clear();
        unresolved.asList().clear();
        var level = Minecraft.getInstance().level;
        if (level == null || !Files.exists(file)) return;
        try {
            for (var entry : JsonParser.parseString(Files.readString(file)).getAsJsonArray()) {
                try {
                    var obj = entry.getAsJsonObject();
                    var nbt = TagParser.parseTag(obj.get("item").getAsString());
                    ItemStack stack = ItemStack.parse(level.registryAccess(), nbt).orElseThrow();
                    list.add(new Goal(new StackKey(stack), Math.clamp(obj.get("amount").getAsInt(), 1, 999),
                            obj.has("recipe") ? obj.get("recipe").getAsString() : null));
                } catch (Exception ignored) {
                    // Preserve goals from a different modpack instead of dropping them on the next save.
                    unresolved.add(entry);
                }
            }
        } catch (IOException | RuntimeException e) {
            LogUtils.getLogger().warn("Could not read JEI crafting goals", e);
        }
    }

    void save() {
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        try {
            JsonArray data = new JsonArray();
            for (Goal goal : list) {
                JsonObject obj = new JsonObject();
                obj.addProperty("item", goal.key.icon().save(level.registryAccess()).toString());
                obj.addProperty("amount", goal.amount);
                if (goal.recipe != null) obj.addProperty("recipe", goal.recipe);
                data.add(obj);
            }
            data.addAll(unresolved);
            Files.createDirectories(file.getParent());
            Path pending = file.resolveSibling("goals.json.tmp");
            Files.writeString(pending, data.toString());
            Files.move(pending, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException e) {
            LogUtils.getLogger().warn("Could not save JEI crafting goals", e);
        }
    }
}
