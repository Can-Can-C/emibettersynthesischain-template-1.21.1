package com.cancan.jeichain;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.mojang.logging.LogUtils;
import mezz.jei.api.constants.RecipeTypes;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.recipe.IFocus;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;

final class JeiCatalog {
    final IJeiRuntime runtime;
    final Planner<StackKey> planner = new Planner<>(this::recipes);
    private final Map<StackKey, List<Planner.Recipe<StackKey>>> cache = new HashMap<>();
    private final Map<String, CraftingRecipe> executable = new HashMap<>();

    JeiCatalog(IJeiRuntime runtime) {
        this.runtime = runtime;
    }

    ItemStack hovered(Screen screen) {
        var type = VanillaTypes.ITEM_STACK;
        ItemStack stack = runtime.getRecipesGui().getIngredientUnderMouse(type).orElse(ItemStack.EMPTY);
        if (!stack.isEmpty()) return stack;
        stack = runtime.getIngredientListOverlay().getIngredientUnderMouse(type);
        if (stack != null && !stack.isEmpty()) return stack;
        stack = runtime.getBookmarkOverlay().getIngredientUnderMouse(type);
        if (stack != null && !stack.isEmpty()) return stack;
        if (screen instanceof AbstractContainerScreen<?> container && container.getSlotUnderMouse() != null) {
            return container.getSlotUnderMouse().getItem();
        }
        return ItemStack.EMPTY;
    }

    private IFocus<ItemStack> focus(StackKey key) {
        return runtime.getJeiHelpers().getFocusFactory().createFocus(
                RecipeIngredientRole.OUTPUT, VanillaTypes.ITEM_STACK, key.icon());
    }

    void show(StackKey key) {
        runtime.getRecipesGui().show(focus(key));
    }

    CraftingRecipe crafting(String id) {
        return executable.get(id);
    }

    List<Planner.Recipe<StackKey>> recipes(StackKey key) {
        return cache.computeIfAbsent(key, this::lookup);
    }

    private List<Planner.Recipe<StackKey>> lookup(StackKey key) {
        List<Planner.Recipe<StackKey>> result = new ArrayList<>();
        var focus = focus(key);
        add(result, key, focus, RecipeTypes.CRAFTING);
        add(result, key, focus, RecipeTypes.SMELTING);
        add(result, key, focus, RecipeTypes.BLASTING);
        add(result, key, focus, RecipeTypes.STONECUTTING);
        return List.copyOf(result);
    }

    private <R extends Recipe<?>> void add(List<Planner.Recipe<StackKey>> out, StackKey key,
            IFocus<ItemStack> focus, RecipeType<RecipeHolder<R>> type) {
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        var lookup = runtime.getRecipeManager().createRecipeLookup(type).limitFocus(List.of(focus));
        for (var holder : lookup.get().limit(96).toList()) {
            try {
                R recipe = holder.value();
                ItemStack output = recipe.getResultItem(level.registryAccess());
                if (!key.matches(output)) continue;
                var inputs = recipe.getIngredients();
                if (inputs.isEmpty() || inputs.size() > 9) continue;
                List<List<StackKey>> slots = new ArrayList<>();
                boolean valid = true;
                for (Ingredient input : inputs) {
                    if (input.isEmpty()) {
                        slots.add(List.of());
                        continue;
                    }
                    var options = Arrays.stream(input.getItems()).filter(s -> !s.isEmpty() && input.test(s))
                            .map(StackKey::new).distinct().toList();
                    if (options.isEmpty()) {
                        valid = false;
                        break;
                    }
                    slots.add(options);
                }
                if (!valid) continue;
                int width = recipe instanceof ShapedRecipe shaped ? shaped.getWidth() : 0;
                String id = holder.id().toString();
                // Other JEI categories can be inspected, but must never be placed into a crafting grid.
                boolean supported = !recipe.isSpecial() && (recipe instanceof ShapedRecipe || recipe instanceof ShapelessRecipe);
                if (supported) executable.put(id, (CraftingRecipe) recipe);
                out.add(new Planner.Recipe<>(id, output.getCount(), width, List.copyOf(slots), supported));
            } catch (RuntimeException ex) {
                LogUtils.getLogger().debug("Skipping incompatible JEI recipe {}", holder.id(), ex);
            }
        }
    }
}
