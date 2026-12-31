package com.cancan.emibettersynthesischain.client;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static com.cancan.emibettersynthesischain.client.OutputProgress.Action.*;

/** 直接调用客户端使用的逻辑，无需加载 Minecraft、EMI 或可选 mod。 */
public final class CraftingRegression {
    public static void main(String[] args) {
        outputRequiresConfirmation();
        duplicateInputsShareStock();
        useLastAvailableBatch();
        lookaheadDoesNotOverflow();
        unchangedInventoryStaysClean();
        System.out.println("Crafting regression checks passed (5 groups)");
    }

    private static void outputRequiresConfirmation() {
        OutputProgress empty = new OutputProgress();
        for (int i = 0; i < 9; i++) {
            check(empty.observe(false, i) == WAIT, "missing output cannot succeed");
        }
        check(empty.observe(false, 9) == TIMEOUT && empty.gain() == 0, "missing output must time out");

        OutputProgress delayed = new OutputProgress();
        check(delayed.observe(false, 3) == WAIT, "allow delayed slot");
        check(delayed.observe(true, 3) == TAKE, "take once");
        check(delayed.observe(true, 3) == WAIT, "do not repeat while syncing");
        check(delayed.observe(false, 7) == CONFIRMED && delayed.gain() == 4, "only count this step's gain");

        OutputProgress rejected = new OutputProgress();
        check(rejected.observe(true, 7) == TAKE, "next step takes a fresh baseline");
        for (int i = 0; i < 9; i++) {
            check(rejected.observe(false, 7) == WAIT, "empty slot after take does not prove success");
        }
        check(rejected.observe(false, 7) == TIMEOUT && rejected.gain() == 0, "old gains cannot carry over");
    }

    private static void duplicateInputsShareStock() {
        record Slot(String key, long quantity) {
        }
        Slot x = new Slot("x", 1);
        var inputs = CraftingRules.requirements(List.of(x, x, new Slot("", 0), x, x, new Slot("y", 2)),
                s -> s.key().isEmpty(), Slot::key, Slot::quantity);
        check(inputs.size() == 2, "skip empty slots and group identical ingredients");
        check(inputs.get(0).ingredient() == x && inputs.get(0).amount() == 4, "one X cannot fill four X slots");
        check(inputs.get(1).amount() == 2, "preserve per-slot amount");

        var stock = new CraftingRules.Stock();
        check(stock.consume("x", 1, 1) == 0, "first branch consumes the last X");
        check(stock.consume("x", 1, 1) == 1, "second branch cannot reuse the same X");
        stock.credit("x", 3);
        check(stock.consume("x", 1, 4) == 1, "reuse surplus without adding inventory twice");
        check(stock.consume("y", 3, 5) == 2, "craft only the missing intermediate quantity");
    }

    private static void useLastAvailableBatch() {
        String goal = "goal";
        String intermediate = "intermediate";
        check(CraftingRules.chooseBatch(goal, intermediate, false, true, r -> true, r -> false) == goal,
                "last Y consumed, four X ready: finish one goal");
        check(CraftingRules.chooseBatch(goal, intermediate, false, false, r -> true, r -> false) == null,
                "search for another producer when neither recipe is ready");
        check(CraftingRules.chooseBatch(goal, intermediate, false, true, r -> true, r -> true) == intermediate,
                "keep batching while intermediate inputs are available");
        check(CraftingRules.chooseBatch(goal, intermediate, true, true, r -> true, r -> true) == goal,
                "finish the full window");
    }

    private static void lookaheadDoesNotOverflow() {
        for (long output : new long[] {1, 2, 4, 9, 64}) {
            check(CraftingRules.lookahead(Long.MAX_VALUE, output) == 16, "continuous mode must plan 16 batches");
        }
        check(CraftingRules.lookahead(5, 4) == 2, "partial last batch");
        check(CraftingRules.lookahead(4, 4) == 1, "exact batch");
        check(CraftingRules.lookahead(0, 4) == 0, "completed goal");
    }

    private static void unchangedInventoryStaysClean() {
        InventoryRefresh refresh = new InventoryRefresh();
        AtomicInteger samples = new AtomicInteger();
        check(refresh.changed(0, 1, false, () -> 17), "initial snapshot");
        for (int tick = 1; tick <= 100; tick++) {
            for (int frame = 0; frame < 3; frame++) {
                check(!refresh.changed(tick, 1, false, () -> {
                    samples.incrementAndGet();
                    return 17;
                }), "stable inventory should not invalidate the tree");
            }
        }
        check(samples.get() == 20, "sample once per five ticks, independent of frame rate");
        check(refresh.changed(105, 1, false, () -> 18), "quantity changed");
        check(refresh.changed(105, 2, false, () -> 18), "menu switched in same tick");
        check(refresh.changed(105, 2, true, () -> 18), "network option changed");
        check(refresh.changed(110, 2, true, () -> 19), "network quantity changed");
    }

    private static void check(boolean ok, String description) {
        if (!ok) {
            throw new AssertionError(description);
        }
    }
}
