package com.cancan.emibettersynthesischain.client;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToLongFunction;

/** 树预览和实际放料共用的单批需求与批次计算。 */
final class CraftingRules {
    static final int MAX_BATCHES = 16;

    private CraftingRules() {
    }

    record Need<T>(T ingredient, long amount) {
    }

    /** 一次预览内的兄弟节点共享余量，独立预览不改变真实库存。 */
    static final class Stock {
        private final Map<String, Long> remaining = new HashMap<>();

        long consume(String key, long owned, long requested) {
            long available = remaining.getOrDefault(key, owned);
            long used = Math.min(available, requested);
            remaining.put(key, available - used);
            return requested - used;
        }

        void credit(String key, long surplus) {
            if (surplus > 0) {
                remaining.merge(key, surplus, Math::addExact);
            }
        }
    }

    static <T> List<Need<T>> requirements(List<T> slots, Predicate<T> empty,
            Function<T, String> key, ToLongFunction<T> amount) {
        Map<String, Need<T>> needs = new LinkedHashMap<>();
        for (T slot : slots) {
            if (slot == null || empty.test(slot)) {
                continue;
            }
            long count = Math.max(1, amount.applyAsLong(slot));
            needs.merge(key.apply(slot), new Need<>(slot, count),
                    (a, b) -> new Need<>(a.ingredient(), Math.addExact(a.amount(), b.amount())));
        }
        return List.copyOf(needs.values());
    }

    static long batches(long remaining, long output) {
        return remaining <= 0 ? 0 : 1 + (remaining - 1) / Math.max(1, output);
    }

    static int lookahead(long remaining, long output) {
        return (int) Math.min(MAX_BATCHES, batches(remaining, output));
    }

    /** 前瞻是优化，不能阻止已经备齐的最后一批成品。 */
    static <R> R chooseBatch(R goal, R previous, boolean readyForWindow, boolean readyForOne,
            Predicate<R> stillNeeded, Predicate<R> affordable) {
        if (readyForWindow) {
            return goal;
        }
        if (previous != null && stillNeeded.test(previous) && affordable.test(previous)) {
            return previous;
        }
        return readyForOne ? goal : null;
    }
}
