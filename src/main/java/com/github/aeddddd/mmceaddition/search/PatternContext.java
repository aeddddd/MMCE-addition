package com.github.aeddddd.mmceaddition.search;

import com.github.aeddddd.mmceaddition.tile.TileMEPatternAssembly;

/** 新建的试算上下文使用指定样板槽，仅在本次检查及其后续执行中生效。 */
public interface PatternContext {
    boolean mmceaddition$select(TileMEPatternAssembly assembly, int slot);
}
