package com.github.aeddddd.mmceaddition.manager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/** 每种仓室独立的先进先出队列。持有队列锁期间不调用仓室或缓冲方法。 */
final class OutputQueue<T> {
    private final Set<T> registered = ConcurrentHashMap.newKeySet();
    private final Set<T> pending = new LinkedHashSet<>();
    // 延迟队列按到期周期分桶，不占用本轮处理名额。唤醒和卸载均主动移除旧记录。
    private final TreeMap<Long, Set<T>> delayed = new TreeMap<>();
    private final Map<T, Long> due = new HashMap<>();
    private final Map<T, Integer> delays = new HashMap<>();
    private long cycle;
    private int maxDelay = 1;
    private Iterator<T> scan = Collections.emptyIterator();
    private int scanCredit;

    synchronized void register(T tile) { registered.add(tile); }
    synchronized void unregister(T tile) {
        registered.remove(tile);
        pending.remove(tile);
        cancelDelay(tile);
        if (registered.isEmpty()) scan = Collections.emptyIterator();
    }
    synchronized void offer(T tile) {
        if (!registered.contains(tile)) return;
        cancelDelay(tile);
        pending.add(tile);
    }

    private void cancelDelay(T tile) {
        delays.remove(tile);
        Long when = due.remove(tile);
        if (when == null) return;
        Set<T> bucket = delayed.get(when);
        bucket.remove(tile);
        if (bucket.isEmpty()) delayed.remove(when);
    }

    /** 第一次失败仍在下一周期重试，之后按 2、4、8… 周期退避。 */
    synchronized void complete(T tile, boolean remaining, boolean progressed) {
        // 注入过程中有新的生产通知时，以通知为准，不能重新压回休眠队列。
        if (!registered.contains(tile) || pending.contains(tile)) return;
        if (!remaining || progressed || maxDelay <= 1) {
            delays.remove(tile);
            if (remaining) pending.add(tile);
            return;
        }
        int delay = Math.min(maxDelay, Math.max(1, delays.getOrDefault(tile, 0) * 2));
        delays.put(tile, delay);
        if (delay == 1) {
            pending.add(tile);
        } else {
            long when = cycle + delay;
            due.put(tile, when);
            delayed.computeIfAbsent(when, k -> new LinkedHashSet<>()).add(tile);
        }
    }
    int size() { return registered.size(); }
    synchronized int backlog() { return pending.size() + due.size(); }

    synchronized List<T> drain(int limit, int retryCycles) {
        cycle++;
        int cap = Math.max(1, retryCycles);
        // 运行时下调上限或关闭退避，旧任务立即回到 FIFO，仍受配额控制。
        if (cap < maxDelay) {
            for (Set<T> bucket : delayed.values()) pending.addAll(bucket);
            delayed.clear();
            due.clear();
            delays.clear();
        }
        maxDelay = cap;
        while (!delayed.isEmpty() && delayed.firstKey() <= cycle) {
            for (T tile : delayed.pollFirstEntry().getValue()) {
                due.remove(tile);
                pending.add(tile);
            }
        }
        return drain(limit);
    }

    /** 先移出本轮批次，再检查内容；处理时收到的新通知会留在下一批。 */
    synchronized List<T> drain(int limit) {
        if (pending.isEmpty()) return Collections.emptyList();
        int count = limit <= 0 ? pending.size() : Math.min(limit, pending.size());
        List<T> batch = new ArrayList<>(count);
        Iterator<T> it = pending.iterator();
        for (int i = 0; i < count; i++) {
            batch.add(it.next());
            it.remove();
        }
        return batch;
    }

    /** 由服务器线程分帧补扫，每约 100 tick 覆盖一轮。 */
    void rescan(Predicate<T> hasOutput) {
        if (registered.isEmpty()) return;
        scanCredit += registered.size();
        int count = scanCredit / 100;
        scanCredit %= 100;
        if (count == 0) return;
        if (!scan.hasNext()) scan = registered.iterator();
        while (count-- > 0 && scan.hasNext()) {
            T tile = scan.next();
            if (hasOutput.test(tile)) {
                synchronized (this) {
                    if (registered.contains(tile) && !due.containsKey(tile)) pending.add(tile);
                }
            }
        }
    }

    synchronized void clear() {
        pending.clear();
        registered.clear();
        delayed.clear();
        due.clear();
        delays.clear();
        cycle = 0;
        maxDelay = 1;
        scanCredit = 0;
        scan = Collections.emptyIterator();
    }
}
