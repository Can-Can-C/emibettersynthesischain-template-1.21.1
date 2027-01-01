package com.cancan.jeichain;

import com.mojang.logging.LogUtils;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

@Mod(value = "jeichain", dist = Dist.CLIENT)
public final class ChainClient {
    static final KeyMapping PIN = new KeyMapping("key.jeichain.pin", GLFW.GLFW_KEY_G, "category.jeichain");
    private static final KeyMapping PANEL = new KeyMapping("key.jeichain.panel", GLFW.GLFW_KEY_J, "category.jeichain");
    static final KeyMapping CRAFT = new KeyMapping("key.jeichain.craft", GLFW.GLFW_KEY_V, "category.jeichain");
    private static volatile IJeiRuntime runtime;
    private static volatile boolean refresh;
    private static ChainPanel panel;
    private static CraftSession session;

    public ChainClient(IEventBus modBus) {
        modBus.addListener(ChainClient::registerKeys);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, ChainClient::key);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, ChainClient::click);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, ChainClient::scroll);
        NeoForge.EVENT_BUS.addListener(ChainClient::render);
        NeoForge.EVENT_BUS.addListener(ChainClient::tick);
    }

    private static void registerKeys(RegisterKeyMappingsEvent event) {
        event.register(PIN);
        event.register(PANEL);
        event.register(CRAFT);
    }

    static void setRuntime(IJeiRuntime next) {
        runtime = next;
        invalidateRecipes();
    }

    static void invalidateRecipes() {
        refresh = true;
    }

    private static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        var current = runtime;
        if (current == null || mc.player == null || mc.level == null) {
            panel = null;
            session = null;
            return;
        }
        if (refresh || panel == null || panel.catalog.runtime != current) {
            refresh = false;
            session = null;
            panel = new ChainPanel(new JeiCatalog(current));
        }
        if (session != null) {
            try {
                String result = session.tick(mc, panel.catalog);
                if (result != null) stop(result);
            } catch (RuntimeException ex) {
                stop("changed");
                LogUtils.getLogger().warn("Stopped JEI crafting after a menu or recipe error", ex);
            }
        }
        if (area(mc.screen) != null) panel.tick(mc, session != null);
    }

    private static void stop(String message) {
        session = null;
        if (panel != null) panel.message(message);
    }

    static Rect2i area(Screen screen) {
        if (panel == null || !panel.open || runtime != panel.catalog.runtime
                || !(screen instanceof AbstractContainerScreen<?> inv)) return null;
        if ((screen instanceof InventoryScreen s && s.getRecipeBookComponent().isVisible())
                || (screen instanceof CraftingScreen c && c.getRecipeBookComponent().isVisible())) return null;
        int width = Math.min(156, inv.getGuiLeft() - 6);
        return width < 40 || screen.height < 90 ? null : new Rect2i(2, 6, width, screen.height - 12);
    }

    private static void render(ScreenEvent.Render.Post event) {
        var box = area(event.getScreen());
        if (box != null) panel.render(event.getGuiGraphics(), box, event.getMouseX(), event.getMouseY());
    }

    private static void key(ScreenEvent.KeyPressed.Pre event) {
        var mc = Minecraft.getInstance();
        var screen = event.getScreen();
        if (panel == null || panel.catalog.runtime != runtime || mc.player == null) return;
        int key = event.getKeyCode(), scan = event.getScanCode();
        if (session != null && CRAFT.matches(key, scan)) {
            stop("stopped");
            event.setCanceled(true);
            return;
        }
        if (screen.getFocused() instanceof EditBox || panel.catalog.runtime.getIngredientListOverlay().hasKeyboardFocus())
            return;
        if (PANEL.matches(key, scan) && screen instanceof AbstractContainerScreen<?>) {
            if (session != null) stop("stopped");
            panel.open = !panel.open;
            event.setCanceled(true);
        } else if (PIN.matches(key, scan)) {
            var stack = panel.catalog.hovered(screen);
            if (!stack.isEmpty()) {
                if (session != null) stop("stopped");
                panel.toggle(new StackKey(stack));
                event.setCanceled(true);
            }
        } else if (CRAFT.matches(key, scan)) {
            var box = area(screen);
            if (box == null) return;
            int x = (int) (mc.mouseHandler.xpos() * screen.width / mc.getWindow().getScreenWidth());
            int y = (int) (mc.mouseHandler.ypos() * screen.height / mc.getWindow().getScreenHeight());
            var goal = panel.goalAt(box, x, y);
            if (goal == null) return;
            session = new CraftSession(screen, mc.player, goal, Screen.hasShiftDown(), Screen.hasControlDown());
            panel.message("running");
            event.setCanceled(true);
        }
    }

    private static void click(ScreenEvent.MouseButtonPressed.Pre event) {
        if (session != null) stop("stopped");
        var box = area(event.getScreen());
        int x = (int) event.getMouseX(), y = (int) event.getMouseY();
        if (box != null && box.contains(x, y)) {
            event.setCanceled(true);
            panel.click(box, x, y, event.getButton());
        }
    }

    private static void scroll(ScreenEvent.MouseScrolled.Pre event) {
        var box = area(event.getScreen());
        int x = (int) event.getMouseX(), y = (int) event.getMouseY();
        if (box != null && box.contains(x, y) && event.getScrollDeltaY() != 0) {
            event.setCanceled(true);
            if (session != null) stop("stopped");
            panel.scroll(box, x, y, event.getScrollDeltaY() > 0 ? 1 : -1);
        }
    }
}
