package com.cancan.jeichain;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

final class ChainPanel {
    private static final int ROW = 19;
    private static final int TOP = 16;
    private static final int BOTTOM = 16;

    private record Row(int index, int depth, Planner.Node<StackKey> node) {}
    final JeiCatalog catalog;
    private final Goals goals = new Goals();
    private final List<Row> rows = new ArrayList<>();
    private Map<StackKey, Long> stock;
    private int grid;
    private int offset;
    private int cooldown;
    private int messageTime;
    private String message;
    boolean open;

    ChainPanel(JeiCatalog catalog) {
        this.catalog = catalog;
        goals.load();
        open = !goals.list.isEmpty();
    }

    void message(String key) {
        message = key;
        messageTime = 80;
        cooldown = 0;
    }

    void tick(Minecraft mc, boolean busy) {
        if (messageTime > 0 && !busy) messageTime--;
        int size = CraftSession.gridSize(mc.screen, mc.player);
        if (size == 0) size = 3;
        if (grid == size && cooldown-- > 0) return;
        cooldown = 4;
        var current = CraftSession.stock(mc.player);
        if (grid == size && current.equals(stock)) return;
        grid = size;
        stock = current;
        rows.clear();
        for (int i = 0; i < goals.list.size(); i++) {
            var goal = goals.list.get(i);
            append(i, 0, catalog.planner.plan(goal.key(), goal.amount(), grid, stock, goal.recipe()).root());
        }
    }

    private void append(int index, int depth, Planner.Node<StackKey> node) {
        rows.add(new Row(index, depth, node));
        for (var child : node.children()) append(index, depth + 1, child);
    }

    void toggle(StackKey key) {
        open = true;
        if (!goals.list.removeIf(goal -> key.equals(goal.key()))) {
            goals.list.addFirst(new Goals.Goal(key, 1, null));
            offset = 0;
        }
        changed();
    }

    private void changed() {
        goals.save();
        stock = null;
        cooldown = 0;
        messageTime = 0;
        tick(Minecraft.getInstance(), false);
    }

    private int visible(Rect2i box) {
        return (box.getHeight() - TOP - BOTTOM) / ROW;
    }

    private Row rowAt(Rect2i box, int x, int y) {
        int dy = y - box.getY() - TOP;
        if (!box.contains(x, y) || dy < 0 || dy >= visible(box) * ROW) return null;
        int index = offset + dy / ROW;
        return index < rows.size() ? rows.get(index) : null;
    }

    Goals.Goal goalAt(Rect2i box, int x, int y) {
        var row = rowAt(box, x, y);
        return row != null && row.depth == 0 ? goals.list.get(row.index) : null;
    }

    void click(Rect2i box, int x, int y, int button) {
        var row = rowAt(box, x, y);
        if (row == null) return;
        if (button == 0) {
            catalog.show(row.node.item());
        } else if (row.depth == 0 && button == 1) {
            goals.list.remove(row.index);
            changed();
        } else if (row.depth == 0 && button == 2) {
            var goal = goals.list.get(row.index);
            var ids = catalog.recipes(goal.key()).stream().map(Planner.Recipe::id).toList();
            int next = goal.recipe() == null ? 0 : ids.indexOf(goal.recipe()) + 1;
            String id = next < ids.size() ? ids.get(next) : null;
            goals.list.set(row.index, new Goals.Goal(goal.key(), goal.amount(), id));
            changed();
        }
    }

    void scroll(Rect2i box, int x, int y, int direction) {
        var row = rowAt(box, x, y);
        if (row != null && row.depth == 0 && !Screen.hasAltDown()) {
            var goal = goals.list.get(row.index);
            int amount = goal.amount();
            if (Screen.hasControlDown()) amount = direction > 0 ? amount * 2 : amount / 2;
            else amount += direction * (Screen.hasShiftDown() ? 10 : 1);
            goals.list.set(row.index, new Goals.Goal(goal.key(), Mth.clamp(amount, 1, 999), goal.recipe()));
            changed();
        } else {
            offset = Mth.clamp(offset - direction, 0, Math.max(0, rows.size() - visible(box)));
        }
    }

    private static Component tr(String key, Object... args) {
        return Component.translatable("jeichain." + key, args);
    }

    void render(GuiGraphics gfx, Rect2i box, int mx, int my) {
        var font = Minecraft.getInstance().font;
        int left = box.getX(), top = box.getY(), width = box.getWidth();
        int right = left + width, bottom = top + box.getHeight();
        int limit = visible(box);
        offset = Mth.clamp(offset, 0, Math.max(0, rows.size() - limit));
        Row hovered = rowAt(box, mx, my);
        gfx.pose().pushPose();
        gfx.pose().translate(0, 0, 300);
        gfx.fill(left, top, right, bottom, 0xe0121923);
        gfx.fill(left, top, right, top + TOP - 1, 0xff20504e);
        String title = tr("title", goals.list.size()).getString();
        gfx.drawString(font, font.plainSubstrByWidth(title, width - 5), left + 3, top + 4, 0xffffff);
        if (rows.isEmpty()) {
            int y = top + TOP + 4;
            for (var line : font.split(tr("empty", ChainClient.PIN.getTranslatedKeyMessage()), width - 8)) {
                if (y + 10 >= bottom - BOTTOM) break;
                gfx.drawString(font, line, left + 4, y, 0xbadbd7);
                y += 10;
            }
        }
        for (int i = offset; i < rows.size() && i < offset + limit; i++) {
            var row = rows.get(i);
            var node = row.node;
            int y = top + TOP + (i - offset) * ROW;
            int x = left + 2 + Math.min(row.depth * 6, Math.max(0, width - 58));
            if (row == hovered || row.depth == 0)
                gfx.fill(left, y, right, y + ROW - 1, row == hovered ? 0xff395458 : 0xff263746);
            var icon = node.item().icon();
            gfx.renderItem(icon, x, y + 1);
            String count = row.depth == 0 ? "×" + node.needed() : node.owned() + "/" + node.needed();
            if (font.width(count) > right - x - 21) count = Long.toString(node.needed());
            int color = node.ready() ? 0x97edbe : 0xff9b8a;
            gfx.drawString(font, font.plainSubstrByWidth(count, right - x - 21), x + 18, y + 5, color);
            int start = x + 22 + font.width(count);
            if (right - start > 10) {
                String name = font.plainSubstrByWidth(icon.getHoverName().getString(), right - start - 2);
                gfx.drawString(font, name, start, y + 5, 0xe4edf4);
            }
        }
        Component footer = messageTime > 0 ? tr("status." + message, ChainClient.CRAFT.getTranslatedKeyMessage())
                : tr("footer", Math.min(rows.size(), offset + limit), rows.size());
        gfx.drawString(font, font.plainSubstrByWidth(footer.getString(), width - 5), left + 3, bottom - 12, 0xffde90);
        gfx.pose().popPose();
        if (hovered != null) {
            List<Component> lines = new ArrayList<>();
            var node = hovered.node;
            lines.add(node.item().icon().getHoverName());
            lines.add(hovered.depth == 0 ? tr("goal", node.needed()) : tr("stock", node.owned(), node.needed()));
            if (node.recipe() != null) {
                lines.add(Component.literal(node.recipe().id()));
                if (!node.recipe().crafting()) lines.add(tr("status.manual"));
            }
            if (hovered.depth == 0) {
                lines.add(tr(goals.list.get(hovered.index).recipe() == null ? "auto" : "fixed"));
                lines.add(tr("controls"));
                lines.add(tr("craft", ChainClient.CRAFT.getTranslatedKeyMessage()));
            }
            if (messageTime > 0) lines.add(footer);
            gfx.renderComponentTooltip(font, lines, mx, my);
        } else if (box.contains(mx, my)) {
            gfx.renderTooltip(font, footer, mx, my);
        }
    }
}
