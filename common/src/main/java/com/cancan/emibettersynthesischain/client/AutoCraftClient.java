package com.cancan.emibettersynthesischain.client;

import org.lwjgl.glfw.GLFW;

import com.cancan.emibettersynthesischain.Config;

import dev.emi.emi.api.recipe.EmiRecipe;
import dev.emi.emi.api.recipe.handler.StandardRecipeHandler;
import dev.emi.emi.api.widget.Bounds;
import dev.emi.emi.registry.EmiRecipeFiller;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.neoforge.client.event.InputEvent;

/**
 * 自动合成客户端：悬停物品 + 快捷键（原始按键事件，仿 EMI 的绑定检测）→ 找"产出该物品的工作台配方"
 * → 用当前界面的 EMI handler 启动纯客户端点击链（ClientCraftChain）。
 */
public final class AutoCraftClient {
    public static final KeyMapping KEY = new KeyMapping(
            "key.emibettersynthesischain.auto_craft", org.lwjgl.glfw.GLFW.GLFW_KEY_V,
            "category.emibettersynthesischain");

    private static final int AMOUNT_MAX = 999;

    /** 调节**指定树**的单次合成数量：dir=±1；Ctrl=翻倍/减半，Shift=±10，否则 ±1。钳制 1-999。 */
    public static void adjustAmount(int treeIndex, int dir, int mods) {
        int old = TreeManager.INSTANCE.getAmount(treeIndex);
        int next;
        if ((mods & GLFW.GLFW_MOD_CONTROL) != 0) {
            next = dir > 0 ? Math.min(AMOUNT_MAX, old * 2) : Math.max(1, (old + 1) / 2);
        } else if ((mods & GLFW.GLFW_MOD_SHIFT) != 0) {
            next = clampAmount(old + dir * 10);
        } else {
            next = clampAmount(old + dir);
        }
        TreeManager.INSTANCE.setAmount(treeIndex, next);
        if (next != old) {
            MessageOverlay.show(Component.literal("单次合成数量: " + next), true);
        }
    }

    private static int clampAmount(int v) {
        return Math.max(1, Math.min(AMOUNT_MAX, v));
    }

    private AutoCraftClient() {
    }

    /** 仿 EMI：事件驱动，比较原始 keyCode（不用 KeyMapping.consumeClick，其在屏幕内不可靠）。
     *  V=按当前数量合成（得 N 个最终结果即停）；Shift+V=连续合成（一直合到材料用完）；
     *  Ctrl+V=强制合成（尽力而为）；树模式下 +/-（Shift ±10 / Ctrl 翻倍减半）调节单次合成数量。 */
    public static void onKeyInput(InputEvent.Key event) {
        if (event.getAction() != GLFW.GLFW_PRESS) {
            return;
        }
        int key = event.getKey();
        Minecraft mc = Minecraft.getInstance();
        // 树模式下 +/- 调节**悬停树**的单次合成数量（搜索框输入时不触发）
        boolean plusMinus = key == GLFW.GLFW_KEY_EQUAL || key == GLFW.GLFW_KEY_MINUS
                || key == GLFW.GLFW_KEY_KP_ADD || key == GLFW.GLFW_KEY_KP_SUBTRACT;
        if (TreeMode.isActive() && plusMinus && mc.screen != null
                && !(mc.screen.getFocused() instanceof EditBox)) {
            TreeRenderer.Hit hit = hoveredGoal(mc);
            if (hit == null) {
                return;
            }
            boolean up = key == GLFW.GLFW_KEY_EQUAL || key == GLFW.GLFW_KEY_KP_ADD;
            adjustAmount(hit.treeIndex(), up ? 1 : -1, event.getModifiers());
            return;
        }
        if (key != KEY.getKey().getValue()) {
            return;
        }
        int mods = event.getModifiers();
        boolean repeat = mods == GLFW.GLFW_MOD_SHIFT;
        boolean force = mods == GLFW.GLFW_MOD_CONTROL;
        boolean plain = mods == 0;
        if (!plain && !repeat && !force) {
            return; // 只响应 V / Shift+V / Ctrl+V，排除其它修饰组合
        }
        attemptAutoCraft(repeat, force);
    }

    private static void attemptAutoCraft(boolean repeat, boolean force) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !(mc.screen instanceof AbstractContainerScreen<?>)) {
            return;
        }
        if (mc.screen.getFocused() instanceof EditBox) {
            return; // 正在输入文字，不触发
        }
        TreeRenderer.Hit hit = hoveredGoal(mc);
        if (hit == null) {
            return;
        }
        // 执行树所展示的最后一步配方，避免同产物的另一配方消耗不同材料。
        EmiRecipe recipe = hit.producer();
        RecipeHolder<?> holder = recipe == null ? null : recipe.getBackingRecipe();
        if (holder == null || !(holder.value() instanceof CraftingRecipe)) {
            showFail("该物品无法自动合成（仅工作台配方）");
            return;
        }
        // 纯客户端：需要当前界面有 EMI handler（工作台/背包/AE2 终端/注册过 handler 的模组机器）
        if (!hasHandler(recipe)) {
            showFail("该界面不支持自动合成");
            return;
        }
        // V 定量：传当前悬停树的"单次合成数量"（Shift+V 连续 / Ctrl+V 强制在链条内自动忽略数量限制）
        long target = TreeManager.INSTANCE.getAmount(hit.treeIndex());
        ClientCraftChain.start(recipe, repeat, force, target);
    }

    /** 当前界面是否注册了支持该配方的 EMI handler（纯客户端可合成的前提）。 */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static boolean hasHandler(EmiRecipe recipe) {
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.screen instanceof AbstractContainerScreen)) {
            return false;
        }
        return EmiRecipeFiller.getFirstValidHandler(recipe, (AbstractContainerScreen) mc.screen)
                instanceof StandardRecipeHandler<?>;
    }

    /** 无法合成的红字提示（可在 EMI 设置页关闭）。 */
    private static void showFail(String text) {
        if (Config.AUTO_CRAFT_FAILURE_MESSAGES.get()) {
            MessageOverlay.show(Component.literal(text), false);
        }
    }

    private static TreeRenderer.Hit hoveredGoal(Minecraft mc) {
        if (!TreeMode.isActive()) {
            return null;
        }
        IEmiInternal helper = InternalHelperImpl.INSTANCE;
        Bounds bounds = helper.getFavoritesPanelBounds();
        if (bounds == null) {
            return null;
        }
        double scale = mc.getWindow().getGuiScale();
        int mx = (int) (mc.mouseHandler.xpos() / scale);
        int my = (int) (mc.mouseHandler.ypos() / scale);
        if (!bounds.contains(mx, my)) {
            return null;
        }
        TreeRenderer.Hit hit = TreeRenderer.hitTest(bounds.x(), bounds.y(), bounds.width(), bounds.height(),
                helper.buildTrees(), mx, my);
        return hit != null && hit.isGoal() ? hit : null;
    }
}
