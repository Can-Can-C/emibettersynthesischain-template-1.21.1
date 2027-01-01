package com.cancan.jeichain;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class PlannerRegression {
    private static final Map<String, List<Planner.Recipe<String>>> recipes = new HashMap<>();
    private static final Planner<String> planner = new Planner<>(key -> recipes.getOrDefault(key, List.of()));
    private static int checks;

    private static Planner.Recipe<String> make(String id, int count, int width, String... ingredients) {
        var slots = java.util.Arrays.stream(ingredients)
                .map(s -> s.isEmpty() ? List.<String>of() : List.of(s.split("/"))).toList();
        return new Planner.Recipe<>(id, count, width, slots, true);
    }

    private static Planner.Result<String> plan(String item, int count, Map<String, Long> stock) {
        return planner.plan(item, count, 3, stock, null);
    }

    private static void check(boolean value, String name) {
        checks++;
        if (!value) throw new AssertionError(name);
    }

    public static void main(String[] args) {
        recipes.put("stick", List.of(make("wood", 4, 1, "oak/birch", "oak/birch"),
                make("bamboo", 1, 1, "bamboo", "bamboo")));
        recipes.put("oak", List.of(make("boards", 4, 0, "log")));
        recipes.put("birch", List.of(make("light", 4, 0, "birch_log")));
        var missing = plan("stick", 1, Map.of("oak", 1L));
        check(!missing.root().ready() && missing.first() == null, "do not reuse the same plank twice");
        var mixed = plan("stick", 4, Map.of("oak", 1L, "birch", 1L));
        check(mixed.first().inputs().equals(List.of("oak", "birch")), "mixed tags");
        check(plan("stick", 8, Map.of("log", 1L)).root().ready(), "one log for two batches");
        check(!plan("stick", 9, Map.of("log", 1L)).root().ready(), "round batches up");
        check(plan("stick", 1, Map.of("birch_log", 1L)).first().output().equals("birch"), "tag branch");
        check(plan("stick", 1, Map.of("bamboo", 2L)).first().recipe().id().equals("bamboo"), "alternative");
        check(!planner.plan("stick", 1, 3, Map.of("bamboo", 2L), "wood").root().ready(), "pinned recipe");
        check(!plan("stick", 1, Map.of("stick", 64L)).root().ready(), "request additional outputs");
        recipes.put("handle", List.of(make("handle", 1, 0, "oak")));
        recipes.put("tool", List.of(make("tool", 1, 2, "stick", "", "handle", "oak")));
        check(plan("tool", 1, Map.of("log", 1L)).root().ready(), "share intermediate surplus");
        check(!plan("tool", 1, Map.of("oak", 3L)).root().ready(), "no double counting across siblings");
        var partial = plan("tool", 1, Map.of("oak", 2L));
        check(!partial.root().ready() && partial.first().output().equals("stick"), "partial chain");
        var shape = plan("tool", 1, Map.of("oak", 1L, "stick", 1L, "handle", 1L));
        check(shape.first().inputs().get(1) == null, "preserve shaped holes");
        recipes.put("rail", List.of(make("wide", 1, 3, "oak", "oak", "oak")));
        check(planner.plan("rail", 1, 2, Map.of("oak", 3L), null).first() == null, "2x2 rejects wide recipe");
        check(plan("rail", 1, Map.of("oak", 3L)).root().ready(), "3x3 accepts wide recipe");
        recipes.put("smelted", List.of(new Planner.Recipe<>("furnace", 1, 0, List.of(List.of("ore")), false)));
        var manual = plan("smelted", 1, Map.of("ore", 1L));
        check(manual.root().children().size() == 1 && manual.first() == null, "manual preview only");
        recipes.put("nugget", List.of(make("split", 9, 0, "ingot")));
        recipes.put("ingot", List.of(make("pack", 1, 0, "nugget")));
        check(plan("ingot", 1, Map.of()).first() == null, "cycle terminates");
        check(plan("nugget", 9, Map.of("ingot", 1L)).root().ready(), "cycle with existing stock");
        System.out.println("JEI planner checks passed: " + checks);
    }
}
