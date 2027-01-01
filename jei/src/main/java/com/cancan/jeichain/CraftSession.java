package com.cancan.jeichain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;

/** Execute one verified grid at a time, using only vanilla inventory clicks. */
final class CraftSession {
    private enum Phase { PLAN, PLACE, RESULT, VERIFY }

    private final Screen screen;
    private final AbstractContainerMenu menu;
    private final Goals.Goal goal;
    private final boolean repeat;
    private final boolean partial;
    private final int grid;
    private int remaining;
    private int steps;
    private Phase phase = Phase.PLAN;
    private List<ItemStack> layout;
    private ItemStack expected;
    private int next;
    private int wait;
    private int before;

    CraftSession(Screen screen, Player player, Goals.Goal goal, boolean repeat, boolean partial) {
        this.screen = screen;
        this.menu = player.containerMenu;
        this.grid = gridSize(screen, player);
        this.goal = goal;
        this.remaining = goal.amount();
        this.repeat = repeat;
        this.partial = partial;
    }

    static int gridSize(Screen screen, Player player) {
        if (screen instanceof InventoryScreen inv && inv.getMenu() == player.containerMenu
                && player.containerMenu instanceof InventoryMenu) return 2;
        if (screen instanceof CraftingScreen table && table.getMenu() == player.containerMenu
                && player.containerMenu instanceof CraftingMenu) return 3;
        return 0;
    }

    static Map<StackKey, Long> stock(Player player) {
        Map<StackKey, Long> items = new HashMap<>();
        for (ItemStack stack : player.getInventory().items) {
            if (!stack.isEmpty()) items.merge(new StackKey(stack), (long) stack.getCount(), Long::sum);
        }
        return items;
    }

    // A non-null message terminates the session. Never retry a click on an unknown state.
    String tick(Minecraft mc, JeiCatalog catalog) {
        var player = mc.player;
        if (mc.screen != screen || player == null || mc.gameMode == null || mc.level == null
                || player.containerMenu != menu || !player.isAlive() || player.isSpectator()) return "stopped";
        if (grid == 0) return "screen";
        if (!menu.getCarried().isEmpty()) return "clear";
        return switch (phase) {
            case PLAN -> plan(mc, catalog);
            case PLACE -> place(mc);
            case RESULT -> take(mc);
            case VERIFY -> verify(player);
        };
    }

    private String plan(Minecraft mc, JeiCatalog catalog) {
        if (++steps > 4096) return "limit";
        for (int i = 0; i <= grid * grid; i++) {
            if (menu.getSlot(i).hasItem()) return "clear";
        }
        var plan = catalog.planner.plan(goal.key(), 1, grid, stock(mc.player), goal.recipe());
        var root = plan.root().recipe();
        if (root == null || !root.crafting()) return "manual";
        if (root.width() > grid || root.slots().size() > (root.width() == 0 ? grid : root.width()) * grid)
            return "table";
        var step = plan.first();
        if (step == null || (!partial && !plan.root().ready())) return "missing";
        var recipe = catalog.crafting(step.recipe().id());
        if (recipe == null || !recipe.canCraftInDimensions(grid, grid)) return "manual";
        layout = new ArrayList<>(Collections.nCopies(grid * grid, ItemStack.EMPTY));
        int width = step.recipe().width();
        for (int i = 0; i < step.inputs().size(); i++) {
            var key = step.inputs().get(i);
            if (key == null) continue;
            int index = width == 0 ? i : i / width * grid + i % width;
            layout.set(index, key.icon().copy());
        }
        var input = CraftingInput.of(grid, grid, layout);
        if (!recipe.matches(input, mc.level)) return "manual";
        expected = recipe.assemble(input, mc.level.registryAccess());
        if (!step.output().matches(expected) || expected.getCount() != step.recipe().yield()) return "manual";
        next = 0;
        phase = Phase.PLACE;
        return null;
    }

    private void click(Minecraft mc, int slot, int button, ClickType action) {
        mc.gameMode.handleInventoryMouseClick(menu.containerId, slot, button, action, mc.player);
    }

    private boolean gridMatches(int filled) {
        for (int i = 0; i < layout.size(); i++) {
            ItemStack wanted = i < filled ? layout.get(i) : ItemStack.EMPTY;
            if (!ItemStack.matches(wanted, menu.getSlot(i + 1).getItem())) return false;
        }
        return true;
    }

    private String place(Minecraft mc) {
        if (!gridMatches(next)) return "changed";
        // Limit traffic and leave the cursor empty between ticks.
        while (next < layout.size() && layout.get(next).isEmpty()) next++;
        if (next == layout.size()) {
            phase = Phase.RESULT;
            wait = 0;
            return null;
        }
        ItemStack needed = layout.get(next);
        Slot dest = menu.getSlot(next + 1);
        if (!dest.mayPlace(needed)) return "changed";
        for (Slot source : menu.slots) {
            if (source.container != mc.player.getInventory() || source.getContainerSlot() >= 36
                    || !source.mayPickup(mc.player) || !ItemStack.isSameItemSameComponents(source.getItem(), needed))
                continue;
            click(mc, source.index, 0, ClickType.PICKUP);
            if (!ItemStack.isSameItemSameComponents(menu.getCarried(), needed)) return "changed";
            click(mc, dest.index, 1, ClickType.PICKUP);
            if (!menu.getCarried().isEmpty()) click(mc, source.index, 0, ClickType.PICKUP);
            if (!menu.getCarried().isEmpty() || !ItemStack.matches(dest.getItem(), needed)) return "changed";
            next++;
            return null;
        }
        return "changed";
    }

    private String take(Minecraft mc) {
        if (!gridMatches(layout.size())) return "changed";
        if (++wait > 60) return "timeout";
        Slot result = menu.getSlot(0);
        if (!ItemStack.matches(result.getItem(), expected) || !result.mayPickup(mc.player)) return null;
        int room = 0;
        for (ItemStack stack : mc.player.getInventory().items) {
            if (stack.isEmpty()) room += expected.getMaxStackSize();
            else if (ItemStack.isSameItemSameComponents(stack, expected)) room += stack.getMaxStackSize() - stack.getCount();
        }
        if (room < expected.getCount()) return "full";
        before = count(mc.player);
        click(mc, 0, 0, ClickType.QUICK_MOVE);
        wait = 0;
        phase = Phase.VERIFY;
        return null;
    }

    private int count(Player player) {
        int total = 0;
        for (ItemStack stack : player.getInventory().items) {
            if (ItemStack.isSameItemSameComponents(stack, expected)) total += stack.getCount();
        }
        return total;
    }

    private String verify(Player player) {
        if (++wait > 60) return "timeout";
        int gain = count(player) - before;
        if (wait < 3 || gain < expected.getCount() || menu.getSlot(0).hasItem()) return null;
        if (goal.key().matches(expected) && !repeat) {
            remaining -= expected.getCount();
            if (remaining <= 0) return "done";
        }
        phase = Phase.PLAN;
        return null;
    }
}
