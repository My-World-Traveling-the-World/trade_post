package dev.guoke.tradepost.mc;

import dev.guoke.tradepost.market.Cuisine;
import dev.guoke.tradepost.market.Economy;
import dev.guoke.tradepost.market.RecipePricer;
import dev.guoke.tradepost.market.RecipePricer.Rec;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;

/** 服务端分片采集物品属性。移交后只读，后台计算只接触普通集合和数值。 */
final class PricingBatch {
    private final Map<String, Double> seeds = new HashMap<>();
    private final Map<String, Boolean> edible = new HashMap<>();
    private final Map<String, Boolean> dishes = new HashMap<>();
    private final Map<Rec, Double> floors = new IdentityHashMap<>();
    private final double penalty = Economy.current().craftPenalty;
    private final double labor = Economy.current().stepLabor;
    private final Set<String> fixed;
    private final List<Rec> recipes = new ArrayList<>();

    PricingBatch(Set<String> fixed) { this.fixed = fixed; }

    void capture(Rec recipe, ToDoubleFunction<String> seed, Predicate<String> food, Predicate<String> dish) {
        String output = recipe.output();
        if (!fixed.contains(output)) {
            for (var slot : recipe.slots()) {
                for (String id : slot) seeds.computeIfAbsent(id, seed::applyAsDouble);
            }
            edible.computeIfAbsent(output, food::test);
            if (dishes.computeIfAbsent(output, dish::test)) {
                floors.put(recipe, Cuisine.minPrice(output, recipe.slots()));
            }
        }
        recipes.add(recipe);
    }

    RecipePricer.Result calculate() {
        return RecipePricer.calculate(fixed, recipes, seeds::get,
                r -> edible.get(r.output()) ? 1.0 : penalty, r -> floors.getOrDefault(r, 0.0), labor);
    }

    List<String> cuisinePool(Map<String, Double> prices) {
        return prices.keySet().stream().filter(id -> Boolean.TRUE.equals(dishes.get(id))).sorted().toList();
    }

    List<Rec> recipes() { return List.copyOf(recipes); }
}
