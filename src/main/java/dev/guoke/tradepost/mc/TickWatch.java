package dev.guoke.tradepost.mc;

import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * 服务端 tick 卡死抓栈器。
 *
 * 背景：2026-11-13 03:11 那次整局卡死，服务端连每 60 秒一次的分块遥测都停了，
 * 但因为进程被强制关闭，jstack 抓不到、也没有 crash-report，只能靠猜。
 * 正常运行由 END_SERVER_TICK 报心跳，单机暂停由集成服务器每轮返回时报告，
 * 独立守护线程发现超过 8 秒没有 beat 就把所有线程栈写进 logs/tradepost-hang-*.txt。
 * 只读、只写文件，不改任何游戏状态；开销是每 tick 一次 volatile 写。
 */
public final class TickWatch {
    private static final long STALL_MS = 8000L;      // 服务端 8 秒没 tick 就当卡住
    private static final long REPEAT_MS = 30000L;    // 同一次卡顿里最多每 30 秒抓一份

    private static volatile TickWatch active;
    private final Thread serverThread = Thread.currentThread();
    private final Thread watcher = new Thread(this::loop, "tradepost-tickwatch");
    private volatile long last;

    private TickWatch() { }

    /** 每次进档独立计时。首次 tick 前的世界预热仍在进行，不能当成失去心跳。 */
    public static synchronized void start() {
        stop();
        var session = new TickWatch();
        session.watcher.setDaemon(true);
        session.watcher.setPriority(Thread.MIN_PRIORITY);
        active = session;
        session.watcher.start();
    }

    public static synchronized void stop() {
        var session = active;
        active = null;
        if (session != null) session.watcher.interrupt();
    }

    public static void beat() {
        var session = active;
        if (session != null && session.serverThread == Thread.currentThread()) session.last = System.nanoTime();
    }

    private void loop() {
        long lastDump = 0;
        while (active == this) {
            try {
                Thread.sleep(2000L);
            } catch (InterruptedException e) {
                return;
            }
            long heartbeat = last;
            if (heartbeat == 0 || active != this) continue;
            long ms = (System.nanoTime() - heartbeat) / 1_000_000L;
            if (ms < STALL_MS || heartbeat != last) continue;
            long now = System.nanoTime();
            if (lastDump != 0L && (now - lastDump) / 1_000_000L < REPEAT_MS) continue;
            lastDump = now;
            try {
                dump(ms);
            } catch (Throwable ignored) {
                // 抓栈失败绝不能反过来影响游戏
            }
        }
    }

    private void dump(long stallMs) {
        String stamp = LocalTime.now().format(DateTimeFormatter.ofPattern("HHmmss"));
        Path dir = Paths.get("logs");
        Path file = dir.resolve("tradepost-hang-" + stamp + ".txt").toAbsolutePath();
        Map<Thread, StackTraceElement[]> all = Thread.getAllStackTraces();
        List<Thread> ts = new ArrayList<>(all.keySet());
        ts.sort(Comparator.comparing(Thread::getName));
        Runtime rt = Runtime.getRuntime();
        StringBuilder sb = new StringBuilder(1 << 16);
        sb.append("=== tradepost 卡顿快照 ===\n");
        sb.append("服务端已经 ").append(stallMs).append(" ms 没走过一个 tick\n");
        sb.append("堆：").append((rt.totalMemory() - rt.freeMemory()) >> 20).append(" / ")
          .append(rt.maxMemory() >> 20).append(" MiB，线程数 ").append(ts.size()).append("\n\n");
        for (Thread th : ts) {
            StackTraceElement[] st = all.get(th);
            if (st == null) st = new StackTraceElement[0];
            sb.append('"').append(th.getName()).append("\" #").append(th.threadId()).append(' ').append(th.getState());
            if (th.isDaemon()) sb.append(" daemon");
            sb.append('\n');
            boolean key = th.getName().equals("Server thread") || th.getName().equals("Render thread");
            int lim = key ? 90 : 14;
            for (int i = 0; i < st.length && i < lim; i++) sb.append("\tat ").append(st[i]).append('\n');
            if (st.length > lim) sb.append("\t... 共 ").append(st.length).append(" 帧\n");
            sb.append('\n');
        }
        if (active != this) return;
        try {
            Files.createDirectories(dir);
            try (PrintWriter w = new PrintWriter(Files.newBufferedWriter(file, StandardCharsets.UTF_8))) {
                w.print(sb);
            }
        } catch (Throwable t) {
            dev.guoke.tradepost.Tradepost.LOGGER.warn("[tradepost] 卡顿快照写不出去", t);
            return;
        }
        dev.guoke.tradepost.Tradepost.LOGGER.warn("[tradepost] 服务端卡了 {} ms，线程快照写到 {}", stallMs, file);
    }
}
