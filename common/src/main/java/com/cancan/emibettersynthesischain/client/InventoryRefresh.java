package com.cancan.emibettersynthesischain.client;

import java.util.function.IntSupplier;

/** 同一菜单最多每 5 个客户端 tick 扫描一次库存，切换菜单或 AE2 设置时立即采样。 */
final class InventoryRefresh {
    private boolean sampled;
    private int menuId;
    private boolean includeNetwork;
    private int lastTick;
    private int signature;

    boolean changed(int tick, int menu, boolean network, IntSupplier readInventory) {
        boolean switched = !sampled || menu != menuId || network != includeNetwork;
        if (!switched && tick >= lastTick && tick - lastTick < 5) {
            return false;
        }
        int current = readInventory.getAsInt();
        boolean changed = switched || signature != current;
        menuId = menu;
        includeNetwork = network;
        signature = current;
        lastTick = tick;
        sampled = true;
        return changed;
    }
}
