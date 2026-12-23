package com.github.aeddddd.mmceaddition.util;

import java.util.Objects;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;

/** 不带数量的流体键。禁止将外部可变标签直接作为散列表键。 */
public final class FluidVariant {
    public final Fluid fluid;
    private final NBTTagCompound tag;
    private final int hash;

    public FluidVariant(FluidStack stack) { this(stack.getFluid(), stack.tag); }

    public FluidVariant(Fluid fluid, NBTTagCompound tag) {
        this.fluid = Objects.requireNonNull(fluid);
        this.tag = tag == null ? null : tag.copy();
        hash = 31 * fluid.hashCode() + Objects.hashCode(this.tag);
    }

    public FluidStack stack(int amount) {
        return new FluidStack(fluid, amount, tag == null ? null : tag.copy());
    }

    public boolean matches(FluidStack stack) {
        return stack.getFluid() == fluid && Objects.equals(tag, stack.tag);
    }

    @Override public int hashCode() { return hash; }
    @Override public boolean equals(Object other) {
        if (!(other instanceof FluidVariant)) return false;
        FluidVariant v = (FluidVariant) other;
        return fluid == v.fluid && Objects.equals(tag, v.tag);
    }
    @Override public String toString() { return fluid.getName() + ":" + tag; }
}
