package dev.guoke.tradepost.mc;

import dev.guoke.tradepost.market.Catalog;
import dev.guoke.tradepost.market.Categories;
import dev.guoke.tradepost.market.Economy;
import dev.guoke.tradepost.market.RecipePricer;
import java.nio.file.Files;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

/** 独立于游戏的首进、重载与配方计算对照。 */
public final class PricingRegression {
    public static void main(String[] args) throws Exception {
        var directory = Files.createTempDirectory("tradepost-categories");
        var file = directory.resolve("categories.json");
        try {
            Files.writeString(file, """
                    {"fruit":{"names":["apple"],"exclude":["rotten"],"price":2.5},
                     "second":{"tags":["#fruit"],"price":4.5}}
                    """);
            var data = Categories.load(directory);
            var catalog = new Catalog() {
                int calls;
                public List<String> expand(String id) { return List.of("apple", "berry"); }
                public boolean banned(String id) { return id.equals("banned_apple"); }
                public double value(String id) { return data.priceOf(this, id); }
                public List<String> categoryIds() { return List.of("apple", "rotten_apple", "banned_apple"); }
                public List<String> all() {
                    if (++calls > 1) throw new AssertionError("定价回调商品目录");
                    return categoryIds().stream().filter(id -> value(id) > 0).toList();
                }
            };
            if (!catalog.all().equals(List.of("apple")) || catalog.value("apple") != 2.5
                    || catalog.value("berry") != 4.5) throw new AssertionError("定价或排除条件失效");
            data.invalidate();
            if (catalog.value("apple") != 2.5 || catalog.calls != 1) throw new AssertionError("重载发生重入");
            data.invalidate();
            var one = new Catalog() {
                int checks;
                public List<String> expand(String id) { return List.of("apple", "berry"); }
                public boolean hasCategoryId(String id) { checks++; return id.endsWith("apple"); }
                public List<String> categoryIds() { throw new AssertionError("按件定价不应遍历注册表"); }
                public double value(String id) { return data.priceOf(this, id); }
            };
            if (one.value("apple") != 2.5 || one.value("berry") != 4.5 || one.value("rotten_apple") != 0
                    || one.value("apple") != 2.5 || one.checks != 3) throw new AssertionError("按件缓存或匹配顺序错误");
        } finally {
            Files.deleteIfExists(file);
            Files.deleteIfExists(directory);
        }
        var fixed = Set.of("log");
        var batch = new PricingBatch(fixed);
        var calls = new AtomicInteger();
        for (var recipe : List.of(new RecipePricer.Rec("board", 4, List.of(List.of("log"))),
                new RecipePricer.Rec("stick", 2, List.of(List.of("log", "board"))),
                new RecipePricer.Rec("log", 1, List.of(List.of("stick"))))) {
            batch.capture(recipe, id -> { calls.incrementAndGet(); return 10.0; }, id -> false, id -> false);
        }
        var async = CompletableFuture.supplyAsync(batch::calculate).join();
        if (calls.get() != 2 || RecipePricer.depthOf("stick") != 0) throw new AssertionError("重复采样或提前发布");
        var expected = RecipePricer.compute(fixed, batch.recipes(), id -> 10.0,
                r -> Economy.current().craftPenalty, r -> 0, Economy.current().stepLabor);
        if (!expected.equals(async.prices()) || expected.containsKey("log") || expected.size() != 2)
            throw new AssertionError("配方价格发生变化");
        if (RecipePricer.depthOf("stick") != 2 || async.depths().get("stick") != 2)
            throw new AssertionError("多级配方的制作深度发生变化");
        RecipePricer.publishDepths(null);
        var stale = CompletableFuture.supplyAsync(batch::calculate);
        var fresh = new PricingBatch(Set.of("stick"));
        RecipePricer.publishDepths(fresh.calculate());
        stale.join();
        if (RecipePricer.depthOf("stick") != 0) throw new AssertionError("旧任务污染下一轮");
        for (int i = 0; i < 2; i++) {
            TickWatch.start();
            TickWatch.beat();
            Thread watcher = Thread.getAllStackTraces().keySet().stream()
                    .filter(t -> t.getName().equals("tradepost-tickwatch")).findFirst().orElseThrow();
            TickWatch.stop();
            TickWatch.beat();
            watcher.join(2000L);
            if (watcher.isAlive()) throw new AssertionError("退出世界后仍在监测旧心跳");
        }
        System.out.println("PASS tradepost: catalog, exclusions, single-item pricing, reload, pricing parity, publication, tickwatch restart");
    }
}
