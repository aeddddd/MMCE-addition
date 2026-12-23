package com.github.aeddddd.mmceaddition.virtual;

import com.github.aeddddd.mmceaddition.virtual.MachineMaterialAnalyzer.IngredientGroup;
import com.github.aeddddd.mmceaddition.virtual.MachineMaterialAnalyzer.UpgradeInfo;
import net.minecraft.item.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 装配用料计划。组 → 可选升级位置 → 库存槽；基础材料从组直接连到库存槽。
 * 每个物品槽共享一份容量，同一位置的多个升级合计每份最多抵扣一件。
 * 先分配升级，后开放基础材料。反向边允许把已分配的候选让给只有一种选择的组。
 * 只在成功找到完整分配方案后由装配台提交，试算不修改物品。
 */
final class AssemblyPlan {
    private static final int SOURCE = 0, SINK = 1;
    private final List<List<Edge>> graph = new ArrayList<>();
    private final List<Edge> groups = new ArrayList<>();
    private final List<Edge> positions = new ArrayList<>();
    private final List<Edge> base = new ArrayList<>();
    private final Map<Edge, String> upgrades = new LinkedHashMap<>();
    private final Edge[] stock;
    private final int[] queue;
    private final Edge[] previous;
    private final long limit;

    AssemblyPlan(ItemStack[] items, List<IngredientGroup> requirements, List<UpgradeInfo> options) {
        node();
        node();
        stock = new Edge[items.length];
        long supply = 0, demand = 0;
        for (int i = 0; i < items.length; i++) {
            if (items[i].isEmpty()) continue;
            stock[i] = link(node(), SINK, items[i].getCount());
            supply += items[i].getCount();
        }
        for (IngredientGroup group : requirements) {
            groups.add(link(SOURCE, node(), group.getCount()));
            demand += group.getCount();
        }
        limit = demand == 0 ? 0 : Math.min(Integer.MAX_VALUE, supply / demand);
        Map<Object, Integer> sites = new HashMap<>();
        for (UpgradeInfo option : options) {
            int g = option.getBaseGroupIndex();
            if (g < 0 || g >= groups.size()) continue;
            Object key = option.position == null ? option : option.position;
            for (int i = 0; i < items.length; i++) {
                if (stock[i] == null || !option.accepts(items[i])) continue;
                Integer site = sites.get(key);
                if (site == null) {
                    site = node();
                    sites.put(key, site);
                    positions.add(link(groups.get(g).to, site, 1));
                }
                upgrades.put(link(site, stock[i].from, items[i].getCount()), option.getModifierName());
            }
        }
        for (int g = 0; g < groups.size(); g++) {
            for (int i = 0; i < items.length; i++) {
                if (stock[i] != null && requirements.get(g).accepts(items[i])) {
                    base.add(link(groups.get(g).to, stock[i].from, items[i].getCount()));
                }
            }
        }
        queue = new int[graph.size()];
        previous = new Edge[graph.size()];
    }

    /** 二分过程中重复使用拓扑；最终保留最大可行份数对应的扣料明细。 */
    int prepare(long room) {
        long low = 0, high = Math.min(limit, room);
        if (high <= 0) return 0;
        if (allocate(high)) return (int) high;
        while (high - low > 1) {
            long mid = (high + low) / 2;
            if (allocate(mid)) low = mid;
            else high = mid;
        }
        if (low > 0) allocate(low);
        return (int) low;
    }

    int used(int slot) { return stock[slot] == null ? 0 : (int) stock[slot].reverse.left; }

    Map<String, Integer> recordedUpgrades() {
        Map<String, Integer> result = new LinkedHashMap<>();
        upgrades.forEach((edge, name) -> {
            if (edge.reverse.left > 0) result.merge(name, (int) edge.reverse.left,
                    (a, b) -> (int) Math.min((long) a + b, Integer.MAX_VALUE));
        });
        return result;
    }

    private boolean allocate(long copies) {
        for (List<Edge> edges : graph) for (Edge edge : edges) edge.left = edge.initial;
        for (Edge group : groups) group.left *= copies;
        for (Edge site : positions) site.left = copies;
        if (!upgrades.isEmpty()) {
            for (Edge edge : base) edge.left = 0;
            distribute();
            for (Edge edge : base) edge.left = edge.initial;
        }
        distribute();
        for (Edge group : groups) if (group.left != 0) return false;
        return true;
    }

    /** 优先走直接可用的边，只有候选冲突时才需要搜索增广路径。 */
    private void distribute() {
        for (Edge group : groups) {
            for (Edge edge : graph.get(group.to)) {
                if (group.left == 0) break;
                if (edge.left == 0 || edge.to == SOURCE) continue;
                for (Edge next : graph.get(edge.to)) {
                    if (next.left == 0 || next.initial == 0) continue;
                    Edge end = next.to == SINK ? null : graph.get(next.to).get(0);
                    long n = Math.min(group.left, Math.min(edge.left, next.left));
                    if (end != null) n = Math.min(n, end.left);
                    if (n > 0) {
                        group.send(n);
                        edge.send(n);
                        next.send(n);
                        if (end != null) end.send(n);
                    }
                    if (group.left == 0 || edge.left == 0 || next.to == SINK) break;
                }
            }
        }
        while (augment()) { /* 一次沿整条路径转移可用数量，避免逐件循环。 */ }
    }

    private boolean augment() {
        Arrays.fill(previous, null);
        int head = 0, tail = 0;
        queue[tail++] = SOURCE;
        while (head < tail && previous[SINK] == null) {
            for (Edge edge : graph.get(queue[head++])) {
                if (edge.left == 0 || edge.to == SOURCE || previous[edge.to] != null) continue;
                previous[edge.to] = edge;
                queue[tail++] = edge.to;
                if (edge.to == SINK) break;
            }
        }
        if (previous[SINK] == null) return false;
        long n = Long.MAX_VALUE;
        for (int v = SINK; v != SOURCE; v = previous[v].from) n = Math.min(n, previous[v].left);
        for (int v = SINK; v != SOURCE; v = previous[v].from) previous[v].send(n);
        return true;
    }

    private int node() {
        graph.add(new ArrayList<>());
        return graph.size() - 1;
    }

    private Edge link(int from, int to, int capacity) {
        Edge edge = new Edge(from, to, capacity);
        edge.reverse = new Edge(to, from, 0);
        edge.reverse.reverse = edge;
        graph.get(from).add(edge);
        graph.get(to).add(edge.reverse);
        return edge;
    }

    private static final class Edge {
        final int from, to, initial;
        long left;
        Edge reverse;

        Edge(int from, int to, int initial) {
            this.from = from;
            this.to = to;
            this.initial = initial;
        }

        void send(long count) {
            left -= count;
            reverse.left += count;
        }
    }
}
