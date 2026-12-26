package dev.guoke.tradepost.mc;

import java.util.LinkedHashMap;
import java.util.UUID;
import net.minecraft.class_2338;
import net.minecraft.class_2561;
import net.minecraft.class_3218;
import net.minecraft.class_3222;

/** 只在服务端按刻处理钟触发的开市请求。买卖与结算始终在原调用处完成。 */
public final class BellBoardRequests {
    private record Request(class_3222 player, class_3218 world, class_2338 bell) {}

    private static final LinkedHashMap<UUID, Request> pending = new LinkedHashMap<>();

    private BellBoardRequests() {}

    public static void request(class_3222 player, class_2338 bell) {
        var world = player.method_51469();
        var id = player.method_5667();
        if (Bridge.pricesReadyOrSchedule(world)) {
            pending.remove(id);
            Bridge.openBoard(player);
            return;
        }
        if (pending.put(id, new Request(player, world, bell.method_10062())) == null) {
            player.method_43502(class_2561.method_43470("正在整理价目表，留在钟旁即可自动打开集市"), true);
        }
    }

    /** 每刻最多打开一个延后面板，避免多人首次开市时集中构建报价。 */
    static void tick() {
        if (pending.isEmpty()) return;
        var request = pending.firstEntry().getValue();
        if (!Bridge.pricesReadyOrSchedule(request.world())) return;
        pending.pollFirstEntry();
        var player = request.player();
        if (player.method_14239() || !player.method_5805() || player.method_51469() != request.world()) return;
        // 沿用原版方块交互距离。玩家已打开其他容器、离开或钟已拆除时取消弹窗。
        if (player.field_7512 != player.field_7498 || !player.method_56093(request.bell(), 0.0)) return;
        if (Bridge.isBell(request.world(), request.bell())) Bridge.openBoard(player);
    }

    static void clear() {
        pending.clear();
    }
}
