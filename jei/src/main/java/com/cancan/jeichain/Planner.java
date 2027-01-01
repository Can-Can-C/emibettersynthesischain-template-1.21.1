package com.cancan.jeichain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** A single planning pass supplies both the sidebar and the next physical craft. */
final class Planner<T> {
    record Recipe<T>(String id, int yield, int width, List<List<T>> slots, boolean crafting) {}
    record Node<T>(T item, long needed, long owned, boolean ready, Recipe<T> recipe, List<Node<T>> children) {}
    // Null entries represent empty positions in a shaped recipe.
    record Step<T>(T output, Recipe<T> recipe, List<T> inputs) {}
    record Result<T>(Node<T> root, Step<T> first) {}

    private static final int MAX_DEPTH = 10;
    private static final long MAX_AMOUNT = 1_000_000_000L;
    private final Function<T, List<Recipe<T>>> recipes;
    private final Set<T> ancestors = new HashSet<>();
    private int budget;
    private int grid;

    Planner(Function<T, List<Recipe<T>>> recipes) {
        this.recipes = recipes;
    }

    Result<T> plan(T target, int quantity, int grid, Map<T, Long> inventory, String preferred) {
        this.grid = grid;
        budget = 384;
        ancestors.clear();
        State<T> state = new State<>(inventory);
        Node<T> root = expand(target, Math.max(1, quantity), state, preferred);
        return new Result<>(root, state.first);
    }

    private static final class State<T> {
        final Map<T, Long> stock;
        Step<T> first;

        State(Map<T, Long> inventory) {
            stock = new HashMap<>(inventory);
        }

        void accept(State<T> other) {
            stock.clear();
            stock.putAll(other.stock);
            if (first == null) first = other.first;
        }
    }

    private Node<T> expand(T item, long needed, State<T> state, String preferred) {
        // A goal is a request for new items. Existing intermediate stock is shared across branches.
        long owned = ancestors.isEmpty() ? 0 : Math.min(needed, state.stock.getOrDefault(item, 0L));
        if (owned > 0) state.stock.merge(item, -owned, Long::sum);
        long deficit = needed - owned;
        if (deficit == 0 || ancestors.size() >= MAX_DEPTH || budget <= 0 || !ancestors.add(item)) {
            return new Node<>(item, needed, owned, deficit == 0, null, List.of());
        }
        try {
            List<Recipe<T>> candidates = recipes.apply(item);
            Node<T> fallback = null;
            State<T> saved = null;
            for (Recipe<T> recipe : candidates) {
                if (preferred != null && !preferred.equals(recipe.id())) continue;
                if (--budget < 0) break;
                if (recipe.slots().stream().anyMatch(s -> !s.isEmpty() && ancestors.containsAll(s))) continue;
                State<T> trial = new State<>(state.stock);
                long batches = 1 + (deficit - 1) / recipe.yield();
                boolean ready = recipe.crafting() && recipe.width() <= grid
                        && recipe.slots().size() <= (recipe.width() == 0 ? grid : recipe.width()) * grid;
                Map<List<T>, Integer> groups = new LinkedHashMap<>();
                for (List<T> slot : recipe.slots()) {
                    if (!slot.isEmpty()) groups.merge(slot, 1, Integer::sum);
                }
                if (groups.isEmpty()) continue;
                List<Node<T>> children = new ArrayList<>();
                Map<List<T>, List<T>> selected = new HashMap<>();
                for (var entry : groups.entrySet()) {
                    List<T> choices = entry.getKey();
                    long count = Math.min(MAX_AMOUNT, batches * entry.getValue());
                    List<T> used = new ArrayList<>();
                    selected.put(choices, used);
                    // Mixed tags can use multiple item types in a single batch.
                    for (T choice : choices) {
                        long take = Math.min(count, trial.stock.getOrDefault(choice, 0L));
                        if (take == 0) continue;
                        trial.stock.merge(choice, -take, Long::sum);
                        children.add(new Node<>(choice, take, take, true, null, List.of()));
                        addSlots(used, choice, take, entry.getValue());
                        count -= take;
                        if (count == 0) break;
                    }
                    if (count > 0) {
                        Node<T> child = choose(choices, count, trial);
                        children.add(child);
                        ready &= child.ready();
                        addSlots(used, child.item(), count, entry.getValue());
                    }
                }
                if (ready) {
                    if (trial.first == null) {
                        List<T> inputs = new ArrayList<>();
                        for (var slot : recipe.slots()) {
                            inputs.add(slot.isEmpty() ? null : selected.get(slot).removeFirst());
                        }
                        trial.first = new Step<>(item, recipe, Collections.unmodifiableList(inputs));
                    }
                    trial.stock.merge(item, batches * recipe.yield() - deficit, Long::sum);
                }
                Node<T> node = new Node<>(item, needed, owned, ready, recipe, List.copyOf(children));
                if (ready) {
                    state.accept(trial);
                    return node;
                }
                if (fallback == null) {
                    fallback = node;
                    saved = trial;
                }
            }
            if (saved != null) {
                state.accept(saved);
                return fallback;
            }
            return new Node<>(item, needed, owned, false, null, List.of());
        } finally {
            ancestors.remove(item);
        }
    }

    private Node<T> choose(List<T> choices, long count, State<T> state) {
        Node<T> fallback = null;
        State<T> saved = null;
        for (T choice : choices) {
            if (ancestors.contains(choice) && choices.size() > 1) continue;
            if (--budget < 0) break;
            State<T> trial = new State<>(state.stock);
            Node<T> option = expand(choice, count, trial, null);
            if (option.ready()) {
                state.accept(trial);
                return option;
            }
            if (fallback == null) {
                fallback = option;
                saved = trial;
            }
        }
        if (saved == null) return new Node<>(choices.getFirst(), count, 0, false, null, List.of());
        state.accept(saved);
        return fallback;
    }

    private static <T> void addSlots(List<T> used, T choice, long count, int limit) {
        for (long i = 0; i < count && used.size() < limit; i++) used.add(choice);
    }
}
