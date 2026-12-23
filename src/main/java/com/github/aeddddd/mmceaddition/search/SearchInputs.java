package com.github.aeddddd.mmceaddition.search;

import com.github.aeddddd.mmceaddition.tile.TileInputAssembly;
import com.github.aeddddd.mmceaddition.tile.TileMEPatternAssembly;
import com.github.aeddddd.mmceaddition.tile.slot.PatternAssemblySlot;
import com.github.aeddddd.mmceaddition.util.LongFluidBuffer;
import com.github.aeddddd.mmceaddition.util.LongItemBuffer;
import com.github.aeddddd.mmceaddition.virtual.ItemMachineData;
import com.github.aeddddd.mmceaddition.virtual.TileVirtualParallelHatch;
import hellfirepvp.modularmachinery.common.crafting.helper.ProcessingComponent;
import hellfirepvp.modularmachinery.common.lib.ComponentTypesMM;
import hellfirepvp.modularmachinery.common.lib.RequirementTypesMM;
import hellfirepvp.modularmachinery.common.machine.DynamicMachine;
import hellfirepvp.modularmachinery.common.machine.IOType;
import hellfirepvp.modularmachinery.common.machine.MachineComponent;
import hellfirepvp.modularmachinery.common.machine.RecipeThread;
import hellfirepvp.modularmachinery.common.modifier.RecipeModifier;
import hellfirepvp.modularmachinery.common.tiles.TileItemInputBus;
import hellfirepvp.modularmachinery.common.tiles.base.MachineComponentTileNotifiable;
import hellfirepvp.modularmachinery.common.tiles.base.TileMultiblockMachineController;
import hellfirepvp.modularmachinery.common.util.IOInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.fluids.capability.IFluidTankProperties;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 只在原生搜索到期时采集一次类型并集。工作线程不查世界、AE 网络或任意第三方 Capability。 */
final class SearchInputs {
    private SearchInputs() {}

    static Set<Object> collect(TileMultiblockMachineController controller, RecipeThread thread) {
        DynamicMachine machine = controller.getFoundMachine();
        if (machine == null || CheckEvents.mayHaveCallbacks(machine)
                || !controller.getFoundUpgrades().isEmpty() || !controller.getFoundUpgradeBuses().isEmpty()
                || altersInput(controller.getCustomModifiers().values())) return null;
        if (thread != null && (altersInput(thread.getPermanentModifiers().values())
                || altersInput(thread.getSemiPermanentModifiers().values()))) return null;
        for (List<RecipeModifier> list : controller.getFoundModifiers().values()) if (altersInput(list)) return null;

        // 分组模式会按组独立分配需求，其他版本也可能直接返回平面表，均保留原搜索。
        Map<?, ?> groups = controller.getFoundComponents();
        if (groups.size() != 1) return null;
        Object group = groups.get(0L);
        if (!(group instanceof Map) || ((Map<?, ?>) group).isEmpty()) return null;
        Set<Object> types = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Map.Entry<?, ?> entry : ((Map<?, ?>) group).entrySet()) {
            if (!(entry.getKey() instanceof TileEntity) || !(entry.getValue() instanceof ProcessingComponent)) return null;
            TileEntity tile = (TileEntity) entry.getKey();
            if (tile.isInvalid()) return null;
            ProcessingComponent<?> pc = (ProcessingComponent<?>) entry.getValue();
            MachineComponent<?> component = pc.getComponent();
            if (tile instanceof TileMEPatternAssembly) {
                // 选槽属于具体配方上下文，控制器只持有标记组件。包含所有催化剂作保守上界。
                for (PatternAssemblySlot slot : ((TileMEPatternAssembly) tile).getSlots()) {
                    collectBuffers(types, slot.getInputItemBuffer(), slot.getInputFluidBuffer());
                    for (ItemStack stack : slot.getCatalysts()) if (!stack.isEmpty()) types.add(stack.getItem());
                }
            } else if (tile instanceof TileInputAssembly) {
                TileInputAssembly input = (TileInputAssembly) tile;
                collectBuffers(types, input.getItemBuffer(), input.getFluidBuffer());
            } else if (tile instanceof TileVirtualParallelHatch) {
                if (ItemMachineData.hasUpgrades(((TileVirtualParallelHatch) tile).getDataStack())) return null;
            } else if (tile instanceof MachineComponentTileNotifiable) {
                return null;
            } else if (component.ioType == IOType.INPUT) {
                Object handler = pc.getProvidedComponent();
                if (tile.getClass() == TileItemInputBus.class && handler instanceof IOInventory) {
                    IOInventory items = (IOInventory) handler;
                    for (int i = 0, size = items.getSlots(); i < size; ++i) {
                        ItemStack stack = items.getStackInSlot(i);
                        if (!stack.isEmpty()) types.add(stack.getItem());
                    }
                } else if ("hellfirepvp.modularmachinery.common.tiles.TileFluidInputHatch".equals(tile.getClass().getName())
                        && handler instanceof IFluidHandler) {
                    for (IFluidTankProperties tank : ((IFluidHandler) handler).getTankProperties()) {
                        FluidStack stack = tank.getContents();
                        if (stack != null) types.add(stack.getFluid());
                    }
                } else if (component.getComponentType() != ComponentTypesMM.COMPONENT_ENERGY || ComponentTypesMM.COMPONENT_ENERGY == null) {
                    return null;
                }
            }
        }
        return types;
    }

    private static void collectBuffers(Set<Object> types, LongItemBuffer items, LongFluidBuffer fluids) {
        items.collectTypes(types);
        fluids.collectTypes(types);
    }

    private static boolean altersInput(Iterable<RecipeModifier> modifiers) {
        for (RecipeModifier m : modifiers) {
            if (m == null || (!m.affectsChance() && m.getIOTarget() != IOType.OUTPUT
                    && (m.getTarget() == RequirementTypesMM.REQUIREMENT_ITEM || m.getTarget() == RequirementTypesMM.REQUIREMENT_FLUID))) return true;
        }
        return false;
    }
}
