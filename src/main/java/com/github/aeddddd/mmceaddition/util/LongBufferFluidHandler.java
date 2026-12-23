package com.github.aeddddd.mmceaddition.util;

import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.fluids.capability.IFluidTankProperties;

import javax.annotation.Nullable;

/**
 * 把 {@link LongFluidBuffer} 包装为 {@link IFluidHandler}，供 MMCE 配方输出使用。
 * <p>
 * 与 {@link LongBufferItemHandler} 类似，只接受输入，不允许抽取。
 */
public class LongBufferFluidHandler implements IFluidHandler {

    private final LongFluidBuffer buffer;

    public LongBufferFluidHandler(LongFluidBuffer buffer) {
        this.buffer = buffer;
    }

    /**
     * 返回流体槽属性。
     * <p>
     * 为了通过 MMCE 的配方校验，始终返回 9 个槽位，每个槽位容量为 Integer.MAX_VALUE。
     * 如果缓冲区有流体，按顺序填充前 N 个槽位；其余显示为空。
     */
    @Override
    public IFluidTankProperties[] getTankProperties() {
        return buffer.tankProperties(false);
    }

    @Override
    public int fill(FluidStack resource, boolean doFill) {
        return buffer.fill(resource, doFill);
    }

    @Nullable
    @Override
    public FluidStack drain(FluidStack resource, boolean doDrain) {
        // 输出仓不允许抽取。
        return null;
    }

    @Nullable
    @Override
    public FluidStack drain(int maxDrain, boolean doDrain) {
        return null;
    }
}
