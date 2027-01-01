package com.cancan.jeichain;

import net.minecraft.world.item.ItemStack;

/** Immutable identity for planner maps. The count belongs to the inventory or recipe. */
record StackKey(ItemStack icon) {
    StackKey {
        if (icon.isEmpty()) throw new IllegalArgumentException("Expected a non-empty item");
        icon = icon.copyWithCount(1);
    }

    boolean matches(ItemStack stack) {
        return !stack.isEmpty() && ItemStack.isSameItemSameComponents(icon, stack);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof StackKey key && matches(key.icon);
    }

    @Override
    public int hashCode() {
        return ItemStack.hashItemAndComponents(icon);
    }
}
