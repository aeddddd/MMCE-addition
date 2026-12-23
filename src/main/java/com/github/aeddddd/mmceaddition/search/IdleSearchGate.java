package com.github.aeddddd.mmceaddition.search;

/** 每条普通机器配方线程独立持有。第一次缺料必须跑完整搜索，此后每隔有限次强制复核。 */
public final class IdleSearchGate {
    private RecipeInputIndex missing;
    private int skipped;

    public boolean skip(RecipeInputIndex index, int limit) {
        if (index == null || index != missing || skipped >= limit) {
            missing = index;
            skipped = 0;
            return false;
        }
        skipped++;
        return true;
    }
}
