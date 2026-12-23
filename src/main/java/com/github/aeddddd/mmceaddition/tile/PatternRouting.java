package com.github.aeddddd.mmceaddition.tile;

import com.github.aeddddd.mmceaddition.tile.slot.PatternAssemblySlot;
import com.github.aeddddd.mmceaddition.config.MMCEAdditionConfig;
import com.github.aeddddd.mmceaddition.MMCEAddition;
import hellfirepvp.modularmachinery.common.crafting.MachineRecipe;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.ArrayList;

/** 只缓存静态输出关系。库存、催化剂、修饰符、外部仓室都在每次试算时重新检查。 */
public final class PatternRouting {
    private final IdentityHashMap<MachineRecipe, Route> routes = new IdentityHashMap<>();
    private final Status[] status = new Status[TileMEPatternAssembly.PATTERNS];
    private final MachineRecipe[] successful = new MachineRecipe[TileMEPatternAssembly.PATTERNS];
    private int nextSlot;
    private int streak;
    private int lastSlot = -1;
    private final int[] running = new int[TileMEPatternAssembly.PATTERNS];
    private Object registry;
    private Object machine;
    private List<List<MachineRecipe>> bySlot;
    private long generation;

    private static final class Route {
        final java.util.BitSet mask;
        volatile int cursor;
        Route(java.util.BitSet mask) { this.mask = mask; }
    }

    public static final class Status {
        public final String recipe, error;
        public final int parallel, failures, maximum;
        public final long lastSuccess;
        Status(String recipe, String error, int parallel, int failures, long lastSuccess, int maximum) {
            this.maximum = maximum;
            this.recipe = recipe;
            this.error = error;
            this.parallel = parallel;
            this.failures = failures;
            this.lastSuccess = lastSuccess;
        }
    }

    synchronized void invalidate(int index) {
        generation++;
        routes.clear();
        bySlot = null;
        status[index] = null;
        successful[index] = null;
    }

    public synchronized Status status(int index) { return status[index]; }

    public synchronized int nextSlot() { return nextSlot; }

    public synchronized MachineRecipe preferred(int index) { return successful[index]; }

    public synchronized boolean running(int index) { return running[index] > 0; }

    public synchronized void finish(int index) {
        if (running[index] > 0) running[index]--;
    }

    public synchronized boolean shouldYield(PatternAssemblySlot[] slots) {
        if (streak < 8 || bySlot == null) return false;
        for (int i = 0; i < slots.length; i++) {
            if (i == lastSlot || bySlot.get(i).isEmpty() || running[i] > 0) continue;
            if (!slots[i].getInputItemBuffer().isEmpty() || !slots[i].getInputFluidBuffer().isEmpty()) {
                streak = 0;
                return true;
            }
        }
        return false;
    }

    /** 注册表换代或样板更换后重建反向表。构建期间不持有总成锁。 */
    public List<List<MachineRecipe>> bySlot(Object version, Object owner, Iterable<MachineRecipe> recipes,
            PatternAssemblySlot[] slots, java.util.function.Predicate<MachineRecipe> safe) {
        long before;
        synchronized (this) {
            if (registry != version || machine != owner) {
                registry = version;
                machine = owner;
                generation++;
                routes.clear();
                java.util.Arrays.fill(successful, null);
                bySlot = null;
            }
            if (bySlot != null) return bySlot;
            before = generation;
        }
        List<List<MachineRecipe>> result = new ArrayList<>(slots.length);
        for (int i = 0; i < slots.length; i++) result.add(new ArrayList<>());
        for (MachineRecipe recipe : recipes) {
            if (!safe.test(recipe)) continue;
            java.util.BitSet mask = candidates(slots, recipe);
            for (int i = mask.nextSetBit(0); i >= 0; i = mask.nextSetBit(i + 1)) {
                result.get(i).add(recipe);
            }
        }
        synchronized (this) {
            if (before != generation) return null;
            return bySlot = result;
        }
    }

    private java.util.BitSet candidates(PatternAssemblySlot[] slots, MachineRecipe recipe) {
        return route(slots, recipe).mask;
    }

    public boolean matches(PatternAssemblySlot[] slots, MachineRecipe recipe, int index) {
        return route(slots, recipe).mask.get(index);
    }

    private Route route(PatternAssemblySlot[] slots, MachineRecipe recipe) {
        long version;
        synchronized (this) {
            Route existing = routes.get(recipe);
            if (existing != null) return existing;
            version = generation;
        }
        Route built = new Route(TileMEPatternAssembly.Matcher.candidates(slots, recipe));
        synchronized (this) {
            if (generation != version) return new Route(new java.util.BitSet());
            if (routes.size() >= 4096) routes.clear();
            Route previous = routes.putIfAbsent(recipe, built);
            return previous == null ? built : previous;
        }
    }

    int select(PatternAssemblySlot[] slots, MachineRecipe recipe) {
        Route route = route(slots, recipe);
        return TileMEPatternAssembly.Matcher.choose(slots, recipe, route.mask, route.cursor);
    }

    /** 失败只推进下一次独立检查的起点；不在原上下文中重复调用有副作用的脚本。 */
    public synchronized void record(int index, MachineRecipe recipe, String error, int parallel, boolean started, int maximum) {
        if (started) {
            running[index]++;
            streak = lastSlot == index ? Math.min(8, streak + 1) : 1;
            lastSlot = index;
        }
        Route route = routes.get(recipe);
        if (route != null && !route.mask.get(index)) return;
        if (route != null && (started || !error.isEmpty())) route.cursor = (index + 1) % status.length;
        Status old = status[index];
        String name = recipe.getRegistryName().toString();
        int failures = error.isEmpty() ? 0 : old == null || !old.recipe.equals(name) ? 1
                : Math.min(Integer.MAX_VALUE - 1, old.failures) + 1;
        if (started || !error.isEmpty()) nextSlot = (index + 1) % status.length;
        if (started) successful[index] = recipe;
        else if (successful[index] == recipe) successful[index] = null;
        long last = started ? System.currentTimeMillis() : old == null ? 0 : old.lastSuccess;
        status[index] = new Status(name, error, parallel, failures, last, maximum);
        if (MMCEAdditionConfig.debugPatternAssembly && (failures == 1 || failures % 100 == 0 && failures > 0)) {
            MMCEAddition.LOGGER.info("样板检查失败：线程={} 槽={} 配方={} 并行={} 原因={} 次数={}",
                    Thread.currentThread().getName(), index, name, parallel, error, failures);
        }
    }
}
