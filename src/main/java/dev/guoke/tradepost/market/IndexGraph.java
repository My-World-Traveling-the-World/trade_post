package dev.guoke.tradepost.market;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;

/**
 * 全球饱和在合成链上的传播：金锭被卖烂了，金块、金苹果、金装备也得跟着贱。
 *
 * 规则：成品的指数 = min(自己被打烂的程度, 材料按成本加权的平均指数)。
 * 迭代若干轮，让"锭 → 块 → 装备"这种多层合成也传到位。
 * 纯逻辑，离线可测（配方由 MC 层扫出来塞进来）。
 */
public final class IndexGraph {

    private IndexGraph() {}

    private record Material(String id, double base) {}

    private record Weights(List<Material> inputs, double total) {
        double weighted(Map<String, Double> index, ToDoubleFunction<String> own) {
            double sum = 0;
            for (Material input : inputs) {
                Double inherited = index.get(input.id());
                double value = inherited != null ? inherited : own.applyAsDouble(input.id());
                sum += input.base() * value;
            }
            return sum / total;
        }
    }

    public static Map<String, Double> build(List<RecipePricer.Rec> recs,
                                            ToDoubleFunction<String> ownIndex,
                                            ToDoubleFunction<String> baseOf,
                                            int passes) {
        Map<String, Double> out = new HashMap<>();
        if (recs == null || recs.isEmpty()) return out;

        // 一个产物常常有很多条配方（原版配方 + 各模组同名配方 + 拆包配方）。
        // 这里**不挑最便宜的一条**：只要有任何一条配方用的材料崩了，这个产物就该跟着崩，
        // 否则玩家换个配方合成就能绕开全球饱和。所以取所有配方里加权指数最低的那个。
        Map<String, List<Weights>> byOut = new HashMap<>();
        Map<String, Double> ownCache = new HashMap<>();
        ToDoubleFunction<String> own = id -> ownCache.computeIfAbsent(id, ownIndex::applyAsDouble);

        // 本次重建中只有指数会随轮次变化。底价按物品读一次，各槽只选一次最便宜的材料。
        Map<String, Material> materials = new HashMap<>();
        Function<String, Material> read = id -> new Material(id, baseOf.applyAsDouble(id));
        for (RecipePricer.Rec r : recs) {
            if (r == null || r.output() == null || r.count() <= 0) continue;
            List<Material> inputs = new ArrayList<>(r.slots().size());
            double total = 0;
            for (List<String> slot : r.slots()) {
                Material best = null;
                for (String id : slot) {
                    Material candidate = materials.computeIfAbsent(id, read);
                    if (candidate.base() > 0 && (best == null || candidate.base() < best.base())) best = candidate;
                }
                if (best == null) continue;
                inputs.add(best);
                total += best.base();
            }
            if (total / r.count() <= 0) continue;
            byOut.computeIfAbsent(r.output(), k -> new ArrayList<>()).add(new Weights(inputs, total));
        }

        int n = Math.max(1, passes);
        for (int pass = 0; pass < n; pass++) {
            for (Map.Entry<String, List<Weights>> e : byOut.entrySet()) {
                double best = -1;
                for (Weights weights : e.getValue()) {
                    double w = weights.weighted(out, own);
                    if (w > 0 && (best < 0 || w < best)) best = w;
                }
                if (best < 0) continue;
                double v = Math.min(own.applyAsDouble(e.getKey()), best);
                Double prev = out.get(e.getKey());
                if (prev == null || v < prev) out.put(e.getKey(), v);
            }
        }
        return out;
    }
}
