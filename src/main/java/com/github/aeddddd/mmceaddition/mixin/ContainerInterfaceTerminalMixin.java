package com.github.aeddddd.mmceaddition.mixin;

import com.github.aeddddd.mmceaddition.compat.TerminalPage;
import net.minecraftforge.items.wrapper.RangedWrapper;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.helpers.DualityInterface;
import appeng.helpers.IInterfaceHost;
import com.github.aeddddd.mmceaddition.tile.TileMEPatternAssembly;
import net.minecraft.nbt.NBTTagCompound;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.Objects;

/**
 * Mixin：让 ME 样板总成的内部样板显示在 AE 接口终端（Interface Terminal）中。
 * <p>
 * AE2UEL 的接口终端原生只列出 TileInterface / PartInterface；
 * MMCE 通过自己的 Mixin（{@code MixinContainerInterfaceTerminal}）把 MEPatternProvider 塞进去。
 * 这里用同样的方式注册样板总成：
 * <ul>
 *   <li>{@code regenList} 序列化循环之前（{@code diList.entrySet()} 调用处）：
 *       每个在线样板总成按页创建 InvTracker，避免客户端固定 36 槽的库存越界。
 *       不能放在 TAIL——原生方法在末尾循环里就把 diList 序列化进 NBT 并填充 byId，
 *       TAIL 注入的条目永远不会被发给客户端（MMCE 的同款注入也在序列化循环之前）；</li>
 *   <li>{@code detectAndSendChanges} 中 MMCE 统计点之后：把样板总成的数量与缺失状态
 *       并入 MMCE 的统计字段（randomComplement$total/missing，由 MMCE 的 mixin 合入目标类），
 *       保证终端的"列表有变化"判定与全量同步逻辑对我们同样生效。</li>
 * </ul>
 * 统计注入点选在 MMCE 的重置注入点（isActive ordinal 0）之后、size() 重定向之前，
 * 与 MMCE 的注入/重定向不冲突。
 */
@Mixin(value = appeng.container.implementations.ContainerInterfaceTerminal.class, remap = false)
public class ContainerInterfaceTerminalMixin {

    @Shadow(remap = false)
    private IGrid grid;

    @Shadow(remap = false)
    @Final
    private Map<IInterfaceHost, Object> diList;

    private static Constructor<?> mmceaddition$invTrackerCtor;
    private static Field mmceaddition$invTrackerNameField;
    private static Field mmceaddition$mmceTotalField;
    private static Field mmceaddition$mmceMissingField;
    private static boolean mmceaddition$initFailed = false;

    private static void mmceaddition$ensureInit() throws Exception {
        if (mmceaddition$invTrackerCtor != null || mmceaddition$initFailed) {
            return;
        }
        try {
            Class<?> tracker = Class.forName("appeng.container.implementations.ContainerInterfaceTerminal$InvTracker");
            mmceaddition$invTrackerCtor = tracker.getDeclaredConstructor(
                    DualityInterface.class, net.minecraftforge.items.IItemHandler.class, String.class);
            mmceaddition$invTrackerCtor.setAccessible(true);
            mmceaddition$invTrackerNameField = tracker.getDeclaredField("unlocalizedName");
            mmceaddition$invTrackerNameField.setAccessible(true);
            Class<?> container = appeng.container.implementations.ContainerInterfaceTerminal.class;
            mmceaddition$mmceTotalField = container.getDeclaredField("randomComplement$total");
            mmceaddition$mmceTotalField.setAccessible(true);
            mmceaddition$mmceMissingField = container.getDeclaredField("randomComplement$missing");
            mmceaddition$mmceMissingField.setAccessible(true);
        } catch (Throwable t) {
            mmceaddition$initFailed = true;
            // 不再静默：反射依赖 MMCE 的 ae2 mixin 合入的字段，失败必须可见
            com.github.aeddddd.mmceaddition.MMCEAddition.LOGGER.warn(
                    "ME 样板总成的接口终端集成初始化失败（MMCE 的 ae2 mixin 可能未生效），终端将无法显示总成内样板", t);
            throw t instanceof Exception ? (Exception) t : new Exception(t);
        }
    }

    // 必须在序列化循环（diList.entrySet()）之前放入 diList，否则条目不会被写入 NBT / byId。
    // regenList 是 AE2 自有私有方法，生产环境名字不变，无需 SRG 兼容。
    @Inject(method = "regenList", remap = false,
            at = @At(value = "INVOKE", ordinal = 0, remap = false,
                    target = "Ljava/util/Map;entrySet()Ljava/util/Set;"))
    private void mmceaddition$addPatternAssemblies(NBTTagCompound data, CallbackInfo ci) {
        if (this.grid == null || mmceaddition$initFailed) {
            return;
        }
        try {
            mmceaddition$ensureInit();
            int added = 0;
            for (IGridNode gn : this.grid.getMachines(TileMEPatternAssembly.class)) {
                if (!gn.isActive()) {
                    continue;
                }
                TileMEPatternAssembly assembly = (TileMEPatternAssembly) gn.getMachine();
                DualityInterface duality = assembly.getInterfaceDuality();
                String base = duality.getTermName();
                for (int page = 0; page < TileMEPatternAssembly.PAGES; page++) {
                    int start = page * TileMEPatternAssembly.PAGE_SIZE;
                    RangedWrapper inventory = new RangedWrapper(assembly.getPatterns(), start,
                            start + TileMEPatternAssembly.PAGE_SIZE);
                    Object tracker = mmceaddition$invTrackerCtor.newInstance(
                            duality, inventory, TerminalPage.name(base, page));
                    this.diList.put(TerminalPage.key(assembly, page), tracker);
                }
                added++;
            }
            if (added > 0) {
                com.github.aeddddd.mmceaddition.MMCEAddition.LOGGER.debug(
                        "接口终端：已注册 {} 个 ME 样板总成的样板列表", added);
            }
        } catch (Throwable t) {
            com.github.aeddddd.mmceaddition.MMCEAddition.LOGGER.warn("接口终端注册 ME 样板总成失败", t);
        }
    }

    // detectAndSendChanges 覆写了 Minecraft Container 的方法，生产环境为 SRG 名 func_75142_b；
    // 本项目不生成 refmap，需像 TileEnergyOutputHatchMixin 一样同时列出两个名字。
    @Inject(method = {"detectAndSendChanges", "func_75142_b"}, remap = false,
            at = @At(value = "INVOKE", ordinal = 0, remap = false,
                    target = "Lappeng/api/networking/IGrid;getMachines(Ljava/lang/Class;)Lappeng/api/networking/IMachineSet;"))
    private void mmceaddition$countPatternAssemblies(CallbackInfo ci) {
        if (this.grid == null || mmceaddition$initFailed) {
            return;
        }
        try {
            mmceaddition$ensureInit();
            int total = 0;
            boolean missing = false;
            for (IGridNode gn : this.grid.getMachines(TileMEPatternAssembly.class)) {
                if (!gn.isActive()) {
                    continue;
                }
                total += TileMEPatternAssembly.PAGES;
                Object tracker = this.diList.get(gn.getMachine());
                if (tracker == null) {
                    missing = true;
                    continue;
                }
                String shown = (String) mmceaddition$invTrackerNameField.get(tracker);
                String actual = ((TileMEPatternAssembly) gn.getMachine()).getInterfaceDuality().getTermName();
                if (!Objects.equals(shown, TerminalPage.name(actual, 0))) {
                    missing = true;
                }
            }
            if (total > 0) {
                mmceaddition$mmceTotalField.setInt(this, mmceaddition$mmceTotalField.getInt(this) + total);
                if (missing) {
                    mmceaddition$mmceMissingField.setBoolean(this, true);
                }
            }
        } catch (Throwable ignored) {
        }
    }
}
