package com.github.aeddddd.mmceaddition.tile;

import com.github.aeddddd.mmceaddition.util.FluidVariant;
import appeng.api.AEApi;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.crafting.ICraftingProviderHelper;
import appeng.api.networking.energy.IEnergyGrid;
import appeng.api.networking.energy.IEnergySource;
import appeng.api.networking.events.MENetworkCraftingPatternChange;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.channels.IFluidStorageChannel;
import appeng.api.storage.channels.IItemStorageChannel;
import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IAEItemStack;
import appeng.fluids.util.AEFluidStack;
import appeng.helpers.DualityInterface;
import appeng.helpers.ICustomNameObject;
import appeng.helpers.IInterfaceHost;
import appeng.me.GridAccessException;
import appeng.me.helpers.AENetworkProxy;
import appeng.api.networking.security.IActionSource;
import appeng.tile.inventory.AppEngInternalInventory;
import appeng.util.Platform;
import appeng.util.inv.IAEAppEngInventory;
import appeng.util.inv.InvOperation;
import appeng.util.item.AEItemStack;
import com.github.aeddddd.mmceaddition.MMCEAddition;
import com.github.aeddddd.mmceaddition.RegistryHandler;
import com.github.aeddddd.mmceaddition.compat.NetworkEnergyCompat;
import com.github.aeddddd.mmceaddition.config.MMCEAdditionConfig;
import com.github.aeddddd.mmceaddition.manager.MEAsyncOutputManager;
import com.github.aeddddd.mmceaddition.tile.provider.AssemblyResourceComponents;
import com.github.aeddddd.mmceaddition.tile.slot.PatternAssemblySlot;
import com.github.aeddddd.mmceaddition.util.ItemVariant;
import com.github.aeddddd.mmceaddition.util.LongBufferItemHandler;
import com.github.aeddddd.mmceaddition.util.LongFluidBuffer;
import com.github.aeddddd.mmceaddition.util.LongInputItemHandler;
import com.github.aeddddd.mmceaddition.util.LongItemBuffer;
import github.kasuminova.mmce.common.event.machine.MachineEvent;
import github.kasuminova.mmce.common.event.machine.MachineStructureUpdateEvent;
import appeng.api.implementations.ICraftingPatternItem;
import github.kasuminova.mmce.common.tile.base.MEMachineComponent;
import hellfirepvp.modularmachinery.common.crafting.MachineRecipe;
import hellfirepvp.modularmachinery.common.crafting.helper.ComponentRequirement;
import hellfirepvp.modularmachinery.common.crafting.helper.ProcessingComponent;
import hellfirepvp.modularmachinery.common.crafting.helper.ComponentSelectorTag;
import hellfirepvp.modularmachinery.common.crafting.requirement.RequirementCatalyst;
import hellfirepvp.modularmachinery.common.crafting.requirement.RequirementFluid;
import hellfirepvp.modularmachinery.common.crafting.requirement.RequirementIngredientArray;
import hellfirepvp.modularmachinery.common.crafting.requirement.RequirementItem;
import github.kasuminova.mmce.common.itemtype.ChancedIngredientStack;
import hellfirepvp.modularmachinery.common.machine.IOType;
import hellfirepvp.modularmachinery.common.machine.MachineComponent;
import hellfirepvp.modularmachinery.common.tiles.base.MachineComponentTile;
import hellfirepvp.modularmachinery.common.tiles.base.MachineComponentTileNotifiable;
import hellfirepvp.modularmachinery.common.util.IEnergyHandlerAsync;
import hellfirepvp.modularmachinery.common.util.IItemHandlerImpl;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.text.translation.I18n;
import net.minecraftforge.common.util.Constants;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.CapabilityFluidHandler;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.items.CapabilityItemHandler;
import net.minecraftforge.items.IItemHandlerModifiable;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.*;
import java.util.function.IntSupplier;

/**
 * ME 样板总成 TileEntity。
 * <p>
 * 核心特性：
 * <ul>
 *   <li>360 个样板槽，每个槽独立输入/输出 Long 缓冲</li>
 *   <li>每个槽 12 个独立催化剂物品槽（中键点击样板槽显示）</li>
 *   <li>输出缓冲由 {@link MEAsyncOutputManager} 批量注入 AE</li>
 *   <li>每个配方上下文独立选槽，同一轮的检查、消耗、产出使用同一槽</li>
 * </ul>
 */
public class TileMEPatternAssembly extends MEMachineComponent
        implements MachineComponentTile,
                   MachineComponentTileNotifiable,
                   ICraftingProvider,
                   IAEAppEngInventory,
                   ICustomNameObject,
                   IInterfaceHost {

    public static final int PAGE_SIZE = 36;
    public static final int PAGES = 10;
    public static final int PATTERNS = PAGE_SIZE * PAGES;
    public static final int SLOT_CATALYST_COUNT = PatternAssemblySlot.CATALYST_SLOTS;

    // 360 个样板槽（使用 AppEngInternalInventory 保持与原版一致）
    protected final AppEngInternalInventory patterns;

    /**
     * 接口终端（Interface Terminal）接入所需的 AE 接口二元体。
     * 只用于向终端提供位置/排序/名称等信息，样板库存仍由本类的 patterns 提供
     * （见 ContainerInterfaceTerminalMixin，它会把我们的样板库存注册进终端列表）。
     */
    private final DualityInterface duality;

    // 360 个 PatternAssemblySlot
    protected final PatternAssemblySlot[] slots = new PatternAssemblySlot[PATTERNS];

    // 样板解析缓存：pattern slot index -> ICraftingPatternDetails
    protected final ICraftingPatternDetails[] details = new ICraftingPatternDetails[PATTERNS];

    // 自定义名称
    private String customName = "";

    // 外部自动化与控制器标记组件不持有任何配方的选槽状态。
    private final AggregatedInputItemHandler aggregatedInputItemHandler;
    private final AggregatedInputFluidHandler aggregatedInputFluidHandler;

    // 聚合输出 handler
    private final AggregatedOutputItemHandler aggregatedOutputItemHandler;
    private final AggregatedOutputFluidHandler aggregatedOutputFluidHandler;

    // 网络 RF 能源处理器：直接代理 AE 网络中存储的 RF（AE2Enhanced 能源通道）
    private final NetworkEnergyHandler energyHandler = new NetworkEnergyHandler();

    // 无标签的内置组件复用；配方上下文另行绑定物品、流体的 providedComponent。
    private final ProcessingComponent<IItemHandlerModifiable> itemInputComponent;
    private final ProcessingComponent<IItemHandlerModifiable> itemOutputComponent;
    private final ProcessingComponent<IFluidHandler> fluidInputComponent;
    private final ProcessingComponent<IFluidHandler> fluidOutputComponent;
    private final ProcessingComponent<IEnergyHandlerAsync> energyInputComponent;
    private final ProcessingComponent<IEnergyHandlerAsync> energyOutputComponent;

    @Nonnull
    @Override
    public ItemStack getVisualItemStack() {
        return new ItemStack(RegistryHandler.ME_PATTERN_ASSEMBLY);
    }

    public TileMEPatternAssembly() {
        this.patterns = new AppEngInternalInventory(this, PATTERNS);
        for (int i = 0; i < PATTERNS; i++) {
            this.slots[i] = new PatternAssemblySlot(i, this);
        }
        this.aggregatedInputItemHandler = new AggregatedInputItemHandler(slots, null);
        this.aggregatedInputFluidHandler = new AggregatedInputFluidHandler(slots, null);
        this.aggregatedOutputItemHandler = new AggregatedOutputItemHandler(slots, null);
        this.aggregatedOutputFluidHandler = new AggregatedOutputFluidHandler(slots, null);
        itemInputComponent = new ProcessingComponent<>(new PatternAssemblyItemInputBus(this), aggregatedInputItemHandler, null);
        itemOutputComponent = new ProcessingComponent<>(new PatternAssemblyItemOutputBus(this), aggregatedOutputItemHandler, null);
        fluidInputComponent = new ProcessingComponent<>(new PatternAssemblyFluidInputHatch(this), aggregatedInputFluidHandler, null);
        fluidOutputComponent = new ProcessingComponent<>(new PatternAssemblyFluidOutputHatch(this), aggregatedOutputFluidHandler, null);
        energyInputComponent = new ProcessingComponent<>(new PatternAssemblyEnergyHatch(this), energyHandler, null);
        energyOutputComponent = new ProcessingComponent<>(new PatternAssemblyEnergyOutputHatch(this), energyHandler, null);
        // 与 MMCE 的 MEPatternProvider 相同：proxy 由基类字段初始化，此处已可用
        this.duality = new AssemblyDuality(this.proxy, this);
    }

    /**
     * 接口终端接入用的 DualityInterface。
     * <p>
     * DualityInterface.getInstalledUpgrades 读的是自身的升级库存（恒空），
     * 而接口终端用它决定每行展示多少个样板槽（9 + 9×N）。
     * 每条终端记录单独展示一页，三张扩展卡对应四行。
     */
    private static class AssemblyDuality extends DualityInterface {
        AssemblyDuality(AENetworkProxy proxy, IInterfaceHost host) {
            super(proxy, host);
        }

        @Override
        public int getInstalledUpgrades(appeng.api.config.Upgrades upgrades) {
            if (upgrades == appeng.api.config.Upgrades.PATTERN_EXPANSION) {
                return 3;
            }
            return super.getInstalledUpgrades(upgrades);
        }
    }

    // ==================== IInterfaceHost（接口终端可见性） ====================

    @Override
    public DualityInterface getInterfaceDuality() {
        return duality;
    }

    @Override
    public java.util.EnumSet<EnumFacing> getTargets() {
        return java.util.EnumSet.allOf(EnumFacing.class);
    }

    @Override
    public TileEntity getTileEntity() {
        return this;
    }

    @Override
    public int getInstalledUpgrades(appeng.api.config.Upgrades upgrades) {
        return upgrades == appeng.api.config.Upgrades.PATTERN_EXPANSION ? 3 : 0;
    }

    @Override
    public TileEntity getTile() {
        return this;
    }

    @Override
    public net.minecraftforge.items.IItemHandler getInventoryByName(String name) {
        return duality.getInventoryByName(name);
    }

    @Override
    public com.google.common.collect.ImmutableSet<appeng.api.networking.crafting.ICraftingLink> getRequestedJobs() {
        return duality.getRequestedJobs();
    }

    @Override
    public IAEItemStack injectCraftedItems(appeng.api.networking.crafting.ICraftingLink link, IAEItemStack items, appeng.api.config.Actionable mode) {
        return duality.injectCraftedItems(link, items, mode);
    }

    @Override
    public void jobStateChange(appeng.api.networking.crafting.ICraftingLink link) {
        duality.jobStateChange(link);
    }

    @Override
    public appeng.api.util.IConfigManager getConfigManager() {
        return duality.getConfigManager();
    }

    // ==================== MachineComponentTile ====================

    @Nullable
    @Override
    public MachineComponent<?> provideComponent() {
        // 返回一个可被 Mixin 识别的自定义输入总线组件。
        // 在 RecipeCraftingContext.updateComponents 阶段，Mixin 会把它展开为
        // 物品输入、物品输出、流体输入、流体输出四个独立组件，
        // 从而让同一个 Tile 同时充当输入仓与输出仓。
        return itemInputComponent.getComponent();
    }

    public IItemHandlerModifiable getAggregatedInputItemHandler() {
        return aggregatedInputItemHandler;
    }

    public IFluidHandler getAggregatedInputFluidHandler() {
        return aggregatedInputFluidHandler;
    }

    public IItemHandlerModifiable getAggregatedOutputItemHandler() {
        return aggregatedOutputItemHandler;
    }

    public IFluidHandler getAggregatedOutputFluidHandler() {
        return aggregatedOutputFluidHandler;
    }

    public hellfirepvp.modularmachinery.common.crafting.helper.ProcessingComponent<IItemHandlerModifiable> createItemInputProcessingComponent() {
        return itemInputComponent;
    }

    public hellfirepvp.modularmachinery.common.crafting.helper.ProcessingComponent<IItemHandlerModifiable> createItemOutputProcessingComponent() {
        return itemOutputComponent;
    }

    public hellfirepvp.modularmachinery.common.crafting.helper.ProcessingComponent<IFluidHandler> createFluidInputProcessingComponent() {
        return fluidInputComponent;
    }

    public hellfirepvp.modularmachinery.common.crafting.helper.ProcessingComponent<IFluidHandler> createFluidOutputProcessingComponent() {
        return fluidOutputComponent;
    }

    /**
     * 能源输入组件：让样板总成同时充当能源输入仓，直接消耗网络 RF。
     */
    public hellfirepvp.modularmachinery.common.crafting.helper.ProcessingComponent<IEnergyHandlerAsync> createEnergyInputProcessingComponent() {
        return energyInputComponent;
    }

    /**
     * @return 当前网络中存储的 RF 总量（供诊断命令使用）
     */
    public long getNetworkEnergy() {
        return NetworkEnergyCompat.getStoredEnergy(this);
    }

    /**
     * 可被 Mixin 识别的自定义物品输入总线组件。
     */
    public static class PatternAssemblyItemInputBus extends MachineComponent.ItemBus {
        private final TileMEPatternAssembly assembly;

        public PatternAssemblyItemInputBus(TileMEPatternAssembly assembly) {
            super(IOType.INPUT);
            this.assembly = assembly;
        }

        @Nonnull
        @Override
        public IItemHandlerModifiable getContainerProvider() {
            return assembly.aggregatedInputItemHandler;
        }

        public TileMEPatternAssembly getAssembly() {
            return assembly;
        }
    }

    /**
     * 自定义物品输出总线组件。
     */
    public static class PatternAssemblyItemOutputBus extends MachineComponent.ItemBus {
        private final TileMEPatternAssembly assembly;

        public PatternAssemblyItemOutputBus(TileMEPatternAssembly assembly) {
            super(IOType.OUTPUT);
            this.assembly = assembly;
        }

        @Nonnull
        @Override
        public IItemHandlerModifiable getContainerProvider() {
            return assembly.aggregatedOutputItemHandler;
        }

        public TileMEPatternAssembly getAssembly() {
            return assembly;
        }
    }

    /**
     * 自定义流体输入仓组件。
     */
    public static class PatternAssemblyFluidInputHatch extends MachineComponent.FluidHatch {
        private final TileMEPatternAssembly assembly;

        public PatternAssemblyFluidInputHatch(TileMEPatternAssembly assembly) {
            super(IOType.INPUT);
            this.assembly = assembly;
        }

        @Nonnull
        @Override
        public IFluidHandler getContainerProvider() {
            return assembly.aggregatedInputFluidHandler;
        }

        public TileMEPatternAssembly getAssembly() {
            return assembly;
        }
    }

    /**
     * 自定义流体输出仓组件。
     */
    public static class PatternAssemblyFluidOutputHatch extends MachineComponent.FluidHatch {
        private final TileMEPatternAssembly assembly;

        public PatternAssemblyFluidOutputHatch(TileMEPatternAssembly assembly) {
            super(IOType.OUTPUT);
            this.assembly = assembly;
        }

        @Nonnull
        @Override
        public IFluidHandler getContainerProvider() {
            return assembly.aggregatedOutputFluidHandler;
        }

        public TileMEPatternAssembly getAssembly() {
            return assembly;
        }
    }

    /**
     * 自定义能源输入仓组件。
     * <p>
     * 让 MMCE 的 RequirementEnergy 把样板总成识别为能源输入口，
     * 能量直接来自 AE 网络存储的 RF，不经过任何本地能源仓。
     */
    public static class PatternAssemblyEnergyHatch extends MachineComponent.EnergyHatch {
        private final TileMEPatternAssembly assembly;

        public PatternAssemblyEnergyHatch(TileMEPatternAssembly assembly) {
            super(IOType.INPUT);
            this.assembly = assembly;
        }

        @Nonnull
        @Override
        public IEnergyHandlerAsync getContainerProvider() {
            return assembly.energyHandler;
        }

        public TileMEPatternAssembly getAssembly() {
            return assembly;
        }
    }

    /**
     * 自定义能源输出仓组件。
     * <p>
     * 让 MMCE 的 RequirementEnergy(OUTPUT) 把样板总成识别为能源出口，
     * 配方产出的 RF 直接回注 AE 网络存储。
     */
    public static class PatternAssemblyEnergyOutputHatch extends MachineComponent.EnergyHatch {
        private final TileMEPatternAssembly assembly;

        public PatternAssemblyEnergyOutputHatch(TileMEPatternAssembly assembly) {
            super(IOType.OUTPUT);
            this.assembly = assembly;
        }

        @Nonnull
        @Override
        public IEnergyHandlerAsync getContainerProvider() {
            return assembly.energyHandler;
        }

        public TileMEPatternAssembly getAssembly() {
            return assembly;
        }
    }

    /**
     * 网络 RF 能源处理器。
     * <p>
     * 实现 MMCE 的 long 级异步能源接口，把"当前能量/提取能量"直接映射为
     * 对 AE 网络 RF 存量的查询与扣除（经 {@link NetworkEnergyCompat} 反射调用 AE2Enhanced API）：
     * <ul>
     *   <li>{@link #getCurrentEnergy()}：网络 RF 存量</li>
     *   <li>{@link #extractEnergy(long)}：全有或全无——先模拟确认存量充足再实际扣除，
     *       避免 RequirementEnergy 把部分提取误判为成功</li>
     *   <li>{@link #setCurrentEnergy(long)}：空实现——异步路径不会调用；网络能量不支持本地写回</li>
     *   <li>{@link #receiveEnergy(long)}：配方产 RF 时回注网络（全有或全无，先模拟再实际注入）</li>
     *   <li>未安装 AE2Enhanced 时表现为 0 能量，机器报缺能量，不会崩溃</li>
     * </ul>
     */
    private class NetworkEnergyHandler implements IEnergyHandlerAsync {

        @Override
        public long getCurrentEnergy() {
            return NetworkEnergyCompat.getStoredEnergy(TileMEPatternAssembly.this);
        }

        @Override
        public void setCurrentEnergy(long l) {
            // 异步路径不会调用；网络能量是共享存储，本地写回没有意义
        }

        @Override
        public long getMaxEnergy() {
            return Long.MAX_VALUE;
        }

        @Override
        public boolean extractEnergy(long amount) {
            if (amount <= 0) {
                return true;
            }
            // 全有或全无：先模拟，存量不足则一点不动
            if (NetworkEnergyCompat.extractEnergy(TileMEPatternAssembly.this, amount, true) < amount) {
                return false;
            }
            return NetworkEnergyCompat.extractEnergy(TileMEPatternAssembly.this, amount, false) >= amount;
        }

        @Override
        public boolean receiveEnergy(long amount) {
            // 全有或全无：先模拟确认网络可完整容纳本次产出，再实际回注
            if (NetworkEnergyCompat.insertEnergy(TileMEPatternAssembly.this, amount, true) >= amount) {
                NetworkEnergyCompat.insertEnergy(TileMEPatternAssembly.this, amount, false);
                return true;
            }
            return false;
        }
    }

    // ==================== ICraftingProvider ====================

    @Override
    public void provideCrafting(@Nonnull ICraftingProviderHelper helper) {
        for (int i = 0; i < PATTERNS; i++) {
            ICraftingPatternDetails detail = details[i];
            if (detail != null) {
                helper.addCraftingOption(this, detail);
            }
        }
    }

    @Override
    public boolean pushPattern(@Nonnull ICraftingPatternDetails patternDetails, @Nonnull InventoryCrafting table) {
        if (!proxy.isActive()) {
            return false;
        }

        int slotIndex = findPatternSlot(patternDetails);
        if (slotIndex < 0) {
            return false;
        }

        // 同一配方的材料允许累积到同一槽位（与原版 ME 供应器的共享缓冲同理）：
        // CPU 单 tick 内可连续多次推送同一配方，输入缓冲累积全部材料，
        // 机器端再由并行度决定单次运行消耗多少份，
        // 避免"推一份拒一次"导致 CPU 反复调度卡顿。
        PatternAssemblySlot slot = slots[slotIndex];

        // 收集 InventoryCrafting 中的物品与流体（流体经 AE2FC 假物品解码）
        List<ItemStack> inputs = new ArrayList<>();
        List<FluidStack> fluidInputs = new ArrayList<>();
        for (int i = 0; i < table.getSizeInventory(); i++) {
            ItemStack stack = table.getStackInSlot(i);
            if (stack.isEmpty()) {
                continue;
            }
            FluidStack fluid = decodeFluidInput(stack);
            if (fluid != null) {
                fluidInputs.add(fluid);
            } else {
                inputs.add(stack);
            }
        }
        ItemStack[] itemInputs = inputs.toArray(new ItemStack[0]);
        FluidStack[] decodedFluids = fluidInputs.toArray(new FluidStack[0]);

        // all-or-nothing：物品与流体落在两个独立缓冲上，先只读判定能否全部写入，确认后才真正写入。
        // 只要有一项写不进去就整体拒收且不触碰任何缓冲，让 AE2 在后续 tick 重试该订单；
        // 若在写不进去时谎报成功，CPU 会把材料判为已交付而不再重推该订单，
        // 机器却永远等不到材料，形成不可自愈的挂单。
        if (!slot.tryPush(itemInputs, decodedFluids)) {
            if (MMCEAdditionConfig.debugPatternAssembly) {
                MMCEAddition.LOGGER.warn("MEPatternAssembly at {} 拒收配方推送：slot={}，物品 {} 组，流体 {} 组，原因：{}",
                        getPos(), slotIndex, itemInputs.length, decodedFluids.length,
                        slot.describeRejection(itemInputs, decodedFluids));
            }
            return false;
        }

        if (MMCEAdditionConfig.debugPatternAssembly) {
            MMCEAddition.LOGGER.debug("MEPatternAssembly at {} pushed pattern into slot {} with {} item inputs, {} fluid inputs",
                    getPos(), slotIndex, itemInputs.length, decodedFluids.length);
        }

        // 触发控制器立即尝试启动配方
        notifyNeighbors();

        return true;
    }

    @Override
    public boolean isBusy() {
        // 同一配方的推送总是累积到该配方已有的槽位，不同配方各占独立槽位，
        // 因此只要 CPU 推送的是我们声明过的样板就一定能接收；
        // 返回 true 只会让 CPU 跳过本 provider，人为拖慢发配。
        return false;
    }

    // ==================== 样板管理 ====================

    /** AE2FC（AE2 Fluid Crafting）是否加载：流体样板输入解码依赖它的假物品 API。 */
    private static final boolean AE2FC_LOADED = net.minecraftforge.fml.common.Loader.isModLoaded("ae2fc");

    /**
     * 如果给定的物品堆是 AE2FC 的流体假物品（流体样板推送时的流体载体），
     * 则解码为 {@link FluidStack}；否则返回 null。
     * <p>
     * 与 MMCE 原版 ME Pattern Provider 的处理方式一致：
     * 仅在 AE2FC 加载时才引用其类，保证软依赖安全。
     */
    @Nullable
    private static FluidStack decodeFluidInput(@Nonnull ItemStack stack) {
        if (!AE2FC_LOADED) {
            return null;
        }
        if (!com.glodblock.github.common.item.fake.FakeFluids.isFluidFakeItem(stack)) {
            return null;
        }
        return com.glodblock.github.common.item.fake.FakeItemRegister.getStack(stack);
    }

    private int findPatternSlot(@Nonnull ICraftingPatternDetails patternDetails) {
        // 必须用 equals 比较（与 MMCE 的 MEPatternProvider 用 List.indexOf 同理）：
        // AE2 的 getPatternForItem 每次都 new PatternHelper(...)，
        // CraftingCPU 持有的 details 实例与我们缓存的实例不是同一个对象，
        // 引用比较（==）会永远失配，导致 pushPattern 全部被拒绝。
        // 同一配方固定使用第一个匹配槽位：推送的材料在该槽位输入缓冲中累积，
        // 由机器并行度决定单次运行消耗多少份，实现"下单 N 份一次发配"。
        for (int i = 0; i < PATTERNS; i++) {
            if (details[i] != null && details[i].equals(patternDetails)) {
                return i;
            }
        }
        return -1;
    }

    public void refreshPatterns() {
        for (int i = 0; i < PATTERNS; i++) {
            refreshPattern(i);
        }
        notifyNeighbors();
    }

    protected void refreshPattern(int index) {
        ItemStack patternStack = patterns.getStackInSlot(index);
        ICraftingPatternDetails detail = null;
        if (!patternStack.isEmpty() && patternStack.getItem() instanceof ICraftingPatternItem) {
            detail = ((ICraftingPatternItem) patternStack.getItem()).getPatternForItem(patternStack, world);
        }
        ICraftingPatternDetails previous = details[index];
        details[index] = detail;
        slots[index].setPatternDetails(detail);
        if (!Objects.equals(previous, detail)) routing.invalidate(index);
    }

    // ==================== IAEAppEngInventory ====================

    @Override
    public void onChangeInventory(net.minecraftforge.items.IItemHandler inv, int slot, InvOperation op, ItemStack removed, ItemStack added) {
        if (inv == patterns) {
            refreshPattern(slot);
            if (proxy.isReady()) {
                try {
                    proxy.getGrid().postEvent(new MENetworkCraftingPatternChange(this, proxy.getNode()));
                } catch (GridAccessException ignored) {
                }
            }
        }
    }

    @Override
    public void saveChanges() {
        markDirty();
    }

    // ==================== ICustomNameObject ====================

    @Override
    public String getCustomInventoryName() {
        return hasCustomInventoryName() ? customName : I18n.translateToLocal("tile.mmceaddition.me_pattern_assembly.name");
    }

    @Override
    public boolean hasCustomInventoryName() {
        return customName != null && !customName.isEmpty();
    }

    @Override
    public void setCustomName(String name) {
        this.customName = name;
    }

    // ==================== MachineComponentTileNotifiable ====================

    @Override
    public void onMachineEvent(MachineEvent event) {
        if (event instanceof MachineStructureUpdateEvent) {
            // 普通结构复核不改变可合成列表，避免触发整个 AE 网格的重新计算。
            boolean changed = false;
            for (int i = 0; i < PATTERNS; i++) {
                if (details[i] == null && patterns.getStackInSlot(i).isEmpty()) continue;
                ICraftingPatternDetails previous = details[i];
                refreshPattern(i);
                changed |= !Objects.equals(previous, details[i]);
            }
            if (changed) {
                notifyNeighbors();
                postPatternChangeEvent();
            }
        }
    }

    private void postPatternChangeEvent() {
        if (proxy.isReady()) {
            try {
                proxy.getGrid().postEvent(new MENetworkCraftingPatternChange(this, proxy.getNode()));
            } catch (GridAccessException ignored) {
            }
        }
    }

    public final PatternRouting routing = new PatternRouting();

    public RecipeIO bindRecipe(MachineRecipe recipe) {
        return new RecipeIO(slots, () -> routing.select(slots, recipe));
    }

    /** 只为 MMCE 选择要检查的库存，最终需求、并行度和修饰符仍由 MMCE 验证。 */
    static final class Matcher {
        private Matcher() {}

        static int select(PatternAssemblySlot[] slots, MachineRecipe recipe) {
            return choose(slots, recipe, candidates(slots, recipe), 0);
        }

        static java.util.BitSet candidates(PatternAssemblySlot[] slots, MachineRecipe recipe) {
            java.util.BitSet mask = new java.util.BitSet();
            boolean known = false;
            for (ComponentRequirement<?, ?> req : recipe.getCraftingRequirements()) {
                if (req.getActionType() == IOType.OUTPUT && (req instanceof RequirementFluid
                        || req instanceof RequirementIngredientArray || req instanceof RequirementItem
                        && ((RequirementItem) req).required != null && !((RequirementItem) req).required.isEmpty())) {
                    known = true;
                    break;
                }
            }
            for (int i = 0; i < slots.length; i++) {
                if (slots[i].hasPattern() && (!known || matchesOutputs(slots[i].getPatternDetails(), recipe))) {
                    mask.set(i);
                }
            }
            return mask;
        }

        static int choose(PatternAssemblySlot[] slots, MachineRecipe recipe, java.util.BitSet mask, int cursor) {
            int best = -1, score = -1;
            for (int n = 0; !mask.isEmpty() && n < slots.length; n++) {
                int i = (cursor + n) % slots.length;
                if (!mask.get(i)) continue;
                PatternAssemblySlot slot = slots[i];
                if (!slot.hasPattern()) continue;
                // 外部组件可分担需求，因此预算只影响优先级，不能据此拒绝合法配方。
                int rank = hasInputs(slot, recipe) ? 2
                        : !slot.getInputItemBuffer().isEmpty() || !slot.getInputFluidBuffer().isEmpty() ? 1 : 0;
                if (rank == 2) return i;
                if (rank > score) { best = i; score = rank; }
            }
            return best;
        }

        static boolean hasInputs(PatternAssemblySlot slot, MachineRecipe recipe) {
            LongItemBuffer items = slot.getInputItemBuffer();
            LongFluidBuffer fluids = slot.getInputFluidBuffer();
            if (items.isEmpty() && fluids.isEmpty()) return false;
            Map<ItemVariant, Long> available = null;
            Map<FluidVariant, Long> liquid = null;
            boolean matched = false;
            for (ComponentRequirement<?, ?> req : recipe.getCraftingRequirements()) {
                if (req.getActionType() != IOType.INPUT || req instanceof RequirementCatalyst) continue;
                // chance=0 仍要求原料存在。不能让完全不相关的有库存槽抢先匹配。
                if (req instanceof RequirementItem) {
                    RequirementItem item = (RequirementItem) req;
                    if (available == null) available = items.snapshot();
                    if (!claim(available, item.required, item.oreDictName, item.minAmount, item.chance > 0)) return false;
                } else if (req instanceof RequirementIngredientArray) {
                    // MMCE 的数组是可替代原料，任意一个候选够一份即可。
                    if (available == null) available = items.snapshot();
                    boolean found = false;
                    for (ChancedIngredientStack ingredient : ((RequirementIngredientArray) req).getIngredients()) {
                        if (ingredient != null && claim(available, ingredient.itemStack, ingredient.oreDictName,
                                ingredient.count, ingredient.chance > 0)) {
                            found = true;
                            break;
                        }
                    }
                    if (!found) return false;
                } else if (req instanceof RequirementFluid) {
                    FluidStack fluid = ((RequirementFluid) req).required;
                    if (fluid == null || fluid.amount <= 0) continue;
                    if (liquid == null) liquid = fluids.variants();
                    FluidVariant key = new FluidVariant(fluid);
                    long remaining = liquid.getOrDefault(key, 0L) - fluid.amount;
                    if (remaining < 0) return false;
                    if (((RequirementFluid) req).chance > 0) liquid.put(key, remaining);
                } else continue;
                matched = true;
            }
            return matched;
        }

        private static boolean claim(Map<ItemVariant, Long> buffer, ItemStack stack, String ore, int amount, boolean spend) {
            int needed = Math.max(1, amount);
            if (stack != null && !stack.isEmpty()) {
                ItemVariant key = new ItemVariant(stack);
                long left = buffer.getOrDefault(key, 0L) - needed;
                if (left < 0) return false;
                if (spend) buffer.put(key, left);
                return true;
            }
            if (ore == null || ore.isEmpty() || buffer.isEmpty()) return false;
            long remaining = needed;
            Map<ItemVariant, Long> changes = new HashMap<>();
            for (Map.Entry<ItemVariant, Long> entry : buffer.entrySet()) {
                ItemStack candidate = entry.getKey().toSingleStack();
                for (int id : net.minecraftforge.oredict.OreDictionary.getOreIDs(candidate)) {
                    if (!ore.equals(net.minecraftforge.oredict.OreDictionary.getOreName(id))) continue;
                    long take = Math.min(remaining, entry.getValue());
                    changes.put(entry.getKey(), entry.getValue() - take);
                    remaining -= take;
                    if (remaining == 0) {
                        if (spend) buffer.putAll(changes);
                        return true;
                    }
                    break;
                }
            }
            return false;
        }

        private static boolean matchesOutputs(@Nullable ICraftingPatternDetails details, MachineRecipe recipe) {
            if (details == null) return false;
            // 样板声明的每种产物都必须能由此配方产生，避免仅共享副产物时串单。
            boolean any = false;
            for (IAEItemStack output : details.getCondensedOutputs()) {
                if (output == null) continue;
                if (!produces(recipe, output.createItemStack())) return false;
                any = true;
            }
            return any;
        }

        private static boolean produces(MachineRecipe recipe, ItemStack outputStack) {
                for (ComponentRequirement<?, ?> req : recipe.getCraftingRequirements()) {
                    if (req.getActionType() != IOType.OUTPUT) continue;
                    if (req instanceof RequirementIngredientArray) {
                        for (ChancedIngredientStack ingredient : ((RequirementIngredientArray) req).getIngredients()) {
                            if (ingredient != null && sameItem(ingredient.itemStack, outputStack)) return true;
                        }
                    } else if (req instanceof RequirementItem) {
                        if (sameItem(((RequirementItem) req).required, outputStack)) return true;
                    } else if (req instanceof RequirementFluid) {
                        FluidStack fluid = decodeFluidInput(outputStack);
                        if (fluid != null && fluid.isFluidEqual(((RequirementFluid) req).required)) return true;
                    }
                }
            return false;
        }

        private static boolean sameItem(@Nullable ItemStack a, @Nullable ItemStack b) {
            return a != null && b != null && !a.isEmpty() && !b.isEmpty()
                    && ItemStack.areItemsEqual(a, b) && ItemStack.areItemStackTagsEqual(a, b);
        }
    }

    // ==================== 输出缓冲管理 ====================

    private final java.util.BitSet pendingOutputs = new java.util.BitSet(PATTERNS);

    @Override
    public void gridChanged() {
        super.gridChanged();
        if (pendingOutputs != null && hasAnyOutput() && world != null && !world.isRemote) {
            MEAsyncOutputManager.INSTANCE.markDirty(this);
        }
    }

    public void markOutputDirty(PatternAssemblySlot slot) {
        synchronized (pendingOutputs) { pendingOutputs.set(slot.getIndex()); }
        if (!world.isRemote) {
            MEAsyncOutputManager.INSTANCE.markDirty(this);
        }
    }

    public PatternAssemblySlot[] getSlots() {
        return slots;
    }

    public AppEngInternalInventory getPatterns() {
        return patterns;
    }

    public boolean hasAnyOutput() {
        synchronized (pendingOutputs) { return !pendingOutputs.isEmpty(); }
    }

    public java.util.BitSet takePendingOutputs() {
        synchronized (pendingOutputs) {
            java.util.BitSet batch = (java.util.BitSet) pendingOutputs.clone();
            pendingOutputs.clear();
            return batch;
        }
    }

    public void retryOutputs(java.util.BitSet mask) {
        synchronized (pendingOutputs) { pendingOutputs.or(mask); }
    }

    private void rebuildPendingOutputs() {
        java.util.BitSet mask = new java.util.BitSet();
        for (PatternAssemblySlot slot : slots) {
            if (!slot.getOutputItemBuffer().isEmpty() || !slot.getOutputFluidBuffer().isEmpty()) {
                mask.set(slot.getIndex());
            }
        }
        retryOutputs(mask);
    }

    /**
     * 全部样板槽的输入缓冲（物品 + 流体）中是否还有材料。
     */
    public boolean hasAnyInput() {
        for (PatternAssemblySlot slot : slots) {
            if (!slot.getInputItemBuffer().isEmpty() || !slot.getInputFluidBuffer().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    // ==================== 输入返还 ====================

    /** AE2 物品/流体存储通道（与 {@link MEAsyncOutputManager} 一致）。 */
    private static final IItemStorageChannel ITEM_CHANNEL =
            AEApi.instance().storage().getStorageChannel(IItemStorageChannel.class);
    private static final IFluidStorageChannel FLUID_CHANNEL =
            AEApi.instance().storage().getStorageChannel(IFluidStorageChannel.class);

    /**
     * 把全部样板槽输入缓冲中的物品/流体返还到本方块所在的 ME 网络。
     * <p>
     * 供 GUI 的"返还全部输入"按钮调用：把误推入或长期滞留的材料退回网络重新调度。
     * 注入以本方块的身份（{@link #getSource()}）执行并消耗网络能量，网络拒收的部分
     * （存储空间不足、能量不足或安全权限拦截）保留在缓冲中，不会丢失。
     *
     * @return {@code long[]{已返还物品数, 已返还流体 mB 数}}；未接入或未激活网络时返回 null
     */
    @Nullable
    public long[] returnAllInputsToNetwork() {
        if (world == null || world.isRemote || !proxy.isActive()) {
            return null;
        }
        IGrid grid;
        try {
            grid = proxy.getGrid();
        } catch (GridAccessException ignored) {
            return null;
        }
        IStorageGrid storage = grid.getCache(IStorageGrid.class);
        IEnergySource energy = grid.getCache(IEnergyGrid.class);
        if (storage == null || energy == null) {
            return null;
        }
        IMEMonitor<IAEItemStack> itemMonitor = storage.getInventory(ITEM_CHANNEL);
        IMEMonitor<IAEFluidStack> fluidMonitor = storage.getInventory(FLUID_CHANNEL);

        long itemsReturned = 0;
        long fluidsReturned = 0;
        for (PatternAssemblySlot slot : slots) {
            if (!slot.getInputItemBuffer().isEmpty())
                itemsReturned = addReturned(itemsReturned, injectInputItems(slot.getInputItemHandler(), slot.getInputItemBuffer(), itemMonitor, energy));
            if (!slot.getInputFluidBuffer().isEmpty())
                fluidsReturned = addReturned(fluidsReturned, injectInputFluids(slot.getInputFluidBuffer(), fluidMonitor, energy));
        }
        if (itemsReturned > 0 || fluidsReturned > 0) {
            markDirty();
        }
        return new long[]{itemsReturned, fluidsReturned};
    }

    /**
     * 把物品缓冲注入网络，返回实际注入数量；网络拒收的部分保留在缓冲中。
     * 注入逻辑与 {@link MEAsyncOutputManager} 的输出注入一致。
     */
    private long injectInputItems(LongInputItemHandler handler, LongItemBuffer buffer, IMEMonitor<IAEItemStack> monitor, IEnergySource energy) {
        if (monitor == null) return 0;
        long total = 0;
        for (Map.Entry<ItemVariant, Long> entry : buffer.snapshot().entrySet()) {
            ItemVariant variant = entry.getKey();
            long amount = entry.getValue();
            if (amount <= 0) {
                continue;
            }
            IAEItemStack toInsert = AEItemStack.fromItemStack(variant.toSingleStack());
            if (toInsert == null) {
                continue;
            }
            total = addReturned(total, handler.transfer(variant, amount, offered -> {
                toInsert.setStackSize(offered);
                IAEItemStack leftover = Platform.poweredInsert(energy, monitor, toInsert, source);
                return offered - (leftover == null ? 0 : leftover.getStackSize());
            }));
        }
        return total;
    }

    /**
     * 把流体缓冲注入网络，返回实际注入 mB 数；网络拒收的部分保留在缓冲中。
     */
    private long injectInputFluids(LongFluidBuffer buffer, IMEMonitor<IAEFluidStack> monitor, IEnergySource energy) {
        if (monitor == null) return 0;
        long total = 0;
        for (Map.Entry<FluidVariant, Long> entry : buffer.variants().entrySet()) {
            long amount = entry.getValue();
            if (amount <= 0) {
                continue;
            }
            IAEFluidStack toInsert = AEFluidStack.fromFluidStack(entry.getKey().stack(1));
            if (toInsert == null) {
                continue;
            }
            total = addReturned(total, buffer.transfer(entry.getKey(), amount, offered -> {
                toInsert.setStackSize(offered);
                IAEFluidStack leftover = Platform.poweredInsert(energy, monitor, toInsert, source);
                return offered - (leftover == null ? 0 : leftover.getStackSize());
            }));
        }
        return total;
    }

    // ==================== TOP 兼容用状态汇总 ====================

    /**
     * AE 网络是否已连接且激活（有频道、有能源）。
     */
    public boolean isNetworkActive() {
        return proxy != null && proxy.isActive();
    }

    /**
     * 已放入样板的槽位数（0 ~ PATTERNS）。
     */
    public int getUsedPatternSlotCount() {
        int used = 0;
        for (int i = 0; i < patterns.getSlots(); i++) {
            if (!patterns.getStackInSlot(i).isEmpty()) {
                used++;
            }
        }
        return used;
    }

    /**
     * 全部样板槽的输入物品缓冲总量（个）。
     */
    public long getTotalBufferedInputItems() {
        long total = 0;
        for (PatternAssemblySlot slot : slots) {
            total = addReturned(total, slot.getInputItemBuffer().getTotalAmount());
            if (total < 0) return Long.MAX_VALUE;
        }
        return total;
    }

    /**
     * 全部样板槽的输入流体缓冲总量（mB）。
     */
    public long getTotalBufferedInputFluids() {
        long total = 0;
        for (PatternAssemblySlot slot : slots) {
            total = addReturned(total, slot.getInputFluidBuffer().getTotalAmount());
            if (total < 0) return Long.MAX_VALUE;
        }
        return total;
    }

    /**
     * 全部样板槽的输出物品缓冲总量（个）。
     */
    public long getTotalBufferedOutputItems() {
        long total = 0;
        for (PatternAssemblySlot slot : slots) {
            total = addReturned(total, slot.getOutputItemBuffer().getTotalAmount());
            if (total < 0) return Long.MAX_VALUE;
        }
        return total;
    }

    /**
     * 全部样板槽的输出流体缓冲总量（mB）。
     */
    public long getTotalBufferedOutputFluids() {
        long total = 0;
        for (PatternAssemblySlot slot : slots) {
            total = addReturned(total, slot.getOutputFluidBuffer().getTotalAmount());
            if (total < 0) return Long.MAX_VALUE;
        }
        return total;
    }

    // ==================== 生命周期 ====================

    private boolean registered = false;

    @Override
    public void onLoad() {
        super.onLoad();
        if (world != null && !world.isRemote) {
            if (!registered) {
                MEAsyncOutputManager.INSTANCE.register(this);
                registered = true;
            }
            rebuildPendingOutputs();
            if (hasAnyOutput()) {
                MEAsyncOutputManager.INSTANCE.markDirty(this);
            }
        }
    }

    @Override
    public void invalidate() {
        super.invalidate();
        if (registered) {
            MEAsyncOutputManager.INSTANCE.unregister(this);
            registered = false;
        }
    }

    @Override
    public void onChunkUnload() {
        super.onChunkUnload();
        if (registered) {
            MEAsyncOutputManager.INSTANCE.unregister(this);
            registered = false;
        }
    }

    /**
     * 创建能源输出 ProcessingComponent（配方产 RF 时回注 AE 网络）.
     */
    public ProcessingComponent<?> createEnergyOutputProcessingComponent() {
        return energyOutputComponent;
    }

    /**
     * 创建网络魔力输入 ProcessingComponent；Botania / AE2Enhanced Mana API 不可用时返回 null.
     */
    @Nullable
    public ProcessingComponent<?> createManaInputProcessingComponent() {
        return wrapComponent(AssemblyResourceComponents.createManaInput(this));
    }

    /**
     * 创建网络星能输入 ProcessingComponent；Astral Sorcery / AE2Enhanced Starlight API 不可用时返回 null.
     */
    @Nullable
    public ProcessingComponent<?> createStarlightInputProcessingComponent() {
        return wrapComponent(AssemblyResourceComponents.createStarlightInput(this));
    }

    /**
     * 创建网络源质输入 ProcessingComponent；Thaumcraft / ThaumicEnergistics 不可用时返回 null.
     */
    @Nullable
    public ProcessingComponent<?> createAspectInputProcessingComponent() {
        return wrapComponent(AssemblyResourceComponents.createAspectInput(this));
    }

    /**
     * 把通配 MachineComponent 包装为 ProcessingComponent；null 输入原样返回 null.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    @Nullable
    private static ProcessingComponent<?> wrapComponent(@Nullable MachineComponent<?> component) {
        if (component == null) {
            return null;
        }
        return new ProcessingComponent(component, component.getContainerProvider(), null);
    }

    // ==================== NBT 序列化 ====================

    @Override
    public void readCustomNBT(NBTTagCompound compound) {
        super.readCustomNBT(compound);
        if (compound.hasKey("Patterns")) {
            // AE 反序列化会按存档 Size 缩容，旧版 36 槽必须先扩展。
            NBTTagCompound inventory = compound.getCompoundTag("Patterns").copy();
            inventory.setInteger("Size", PATTERNS);
            patterns.readFromNBT(inventory);
        }
        if (compound.hasKey("Slots")) {
            NBTTagList slotList = compound.getTagList("Slots", Constants.NBT.TAG_COMPOUND);
            // 稀疏存档省略空槽，同一方块再次读入时也要清掉旧内容。
            synchronized (pendingOutputs) { pendingOutputs.clear(); }
            for (PatternAssemblySlot slot : slots) {
                if (!slot.getInputItemBuffer().isEmpty()) slot.getInputItemHandler().clear();
                if (!slot.getInputFluidBuffer().isEmpty()) slot.getInputFluidBuffer().clear();
                if (!slot.getOutputItemBuffer().isEmpty()) slot.getOutputItemBuffer().clear();
                if (!slot.getOutputFluidBuffer().isEmpty()) slot.getOutputFluidBuffer().clear();
                java.util.Arrays.fill(slot.getCatalysts(), ItemStack.EMPTY);
            }
            for (int i = 0; i < slotList.tagCount() && i < PATTERNS; i++) {
                NBTTagCompound data = slotList.getCompoundTagAt(i);
                int index = data.hasKey("PatternIndex") ? data.getInteger("PatternIndex") : i;
                if (index >= 0 && index < PATTERNS) slots[index].readFromNBT(data);
            }
            rebuildPendingOutputs();
        }
        if (compound.hasKey("CustomName")) {
            customName = compound.getString("CustomName");
        }
        refreshPatterns();
    }

    @Override
    public void writeCustomNBT(NBTTagCompound compound) {
        super.writeCustomNBT(compound);
        patterns.writeToNBT(compound, "Patterns");
        NBTTagList slotList = new NBTTagList();
        for (PatternAssemblySlot slot : slots) {
            NBTTagCompound tag = new NBTTagCompound();
            if (!slot.hasAnyCatalyst() && slot.getInputItemBuffer().isEmpty()
                    && slot.getInputFluidBuffer().isEmpty() && slot.getOutputItemBuffer().isEmpty()
                    && slot.getOutputFluidBuffer().isEmpty()) continue;
            tag.setInteger("PatternIndex", slot.getIndex());
            slot.writeToNBT(tag);
            slotList.appendTag(tag);
        }
        compound.setTag("Slots", slotList);
        if (customName != null && !customName.isEmpty()) {
            compound.setString("CustomName", customName);
        }
    }

    // ==================== Capability ====================

    /**
     * 获取 AE2 动作源。
     */
    public IActionSource getSource() {
        return source;
    }

    @Override
    public boolean hasCapability(net.minecraftforge.common.capabilities.Capability<?> capability, @Nullable EnumFacing facing) {
        return capability == CapabilityItemHandler.ITEM_HANDLER_CAPABILITY
                || capability == CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY
                || super.hasCapability(capability, facing);
    }

    @Nullable
    @Override
    public <T> T getCapability(net.minecraftforge.common.capabilities.Capability<T> capability, @Nullable EnumFacing facing) {
        if (capability == CapabilityItemHandler.ITEM_HANDLER_CAPABILITY) {
            return CapabilityItemHandler.ITEM_HANDLER_CAPABILITY.cast(aggregatedInputItemHandler);
        }
        if (capability == CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY) {
            return CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY.cast(aggregatedInputFluidHandler);
        }
        return super.getCapability(capability, facing);
    }

    /**
     * 配方上下文独占一组处理器。按需匹配一次，跨工作线程、组件分组和结构刷新保留结果，
     * 即使启动时耗尽了原料，后续 tick 和完成时也不能改写别的槽。-1 同样是有效的匹配结果。
     */
    public static final class RecipeIO {
        private static final int UNRESOLVED = -2;
        private final IntSupplier findSlot;
        private volatile int active = UNRESOLVED;
        final AggregatedInputItemHandler itemsIn;
        final IFluidHandler fluidsIn;
        final IItemHandlerModifiable itemsOut;
        final IFluidHandler fluidsOut;

        RecipeIO(PatternAssemblySlot[] slots, IntSupplier findSlot) {
            this.findSlot = findSlot;
            itemsIn = new AggregatedInputItemHandler(slots, this);
            fluidsIn = new AggregatedInputFluidHandler(slots, this);
            itemsOut = new AggregatedOutputItemHandler(slots, this);
            fluidsOut = new AggregatedOutputFluidHandler(slots, this);
        }

        int selected() {
            int current = active;
            if (current != UNRESOLVED) return current;
            synchronized (this) {
                if (active == UNRESOLVED) active = findSlot.getAsInt();
                return active;
            }
        }

        public synchronized void reset() { active = UNRESOLVED; }

        public int resolvedSlot() { return active; }

        public synchronized boolean bind(int index) {
            if (index < 0 || index >= PATTERNS || active != UNRESOLVED && active != index) return false;
            active = index;
            return true;
        }

        /** 保留控制器原始标记的顺序和选择标签，绝不改动控制器共享组件。 */
        public void expand(TileMEPatternAssembly tile, int index, List<ProcessingComponent<?>> group) {
            ComponentSelectorTag tag = group.get(index).getTag();
            group.set(index, new ProcessingComponent<>(tile.itemInputComponent.getComponent(), itemsIn, tag));
            group.add(new ProcessingComponent<>(tile.itemOutputComponent.getComponent(), itemsOut, tag));
            group.add(new ProcessingComponent<>(tile.fluidInputComponent.getComponent(), fluidsIn, tag));
            group.add(new ProcessingComponent<>(tile.fluidOutputComponent.getComponent(), fluidsOut, tag));
        }

        /** MMCE 会复用同类需求的检查副本。只为催化剂需求追加只读槽，不改变普通原料预算。 */
        public static List<ProcessingComponent<?>> catalystView(List<ProcessingComponent<?>> original,
                                                                 List<ProcessingComponent<?>> copies) {
            if (original.size() != copies.size()) return copies;
            List<ProcessingComponent<?>> result = null;
            for (int i = 0; i < original.size(); i++) {
                Object input = original.get(i).getProvidedComponent();
                ProcessingComponent<?> copied = copies.get(i);
                if (!(input instanceof AggregatedInputItemHandler)
                        || !(copied.getProvidedComponent() instanceof LongInputItemHandler)) continue;
                AggregatedInputItemHandler handler = (AggregatedInputItemHandler) input;
                int index = handler.resolveActiveSlot();
                if (index < 0 || !handler.slots[index].hasAnyCatalyst()) continue;
                LongInputItemHandler view = ((LongInputItemHandler) copied.getProvidedComponent()).copy();
                view.setCatalystView(handler.slots[index].copyCatalysts());
                if (result == null) result = new ArrayList<>(copies);
                result.set(i, new ProcessingComponent<>((MachineComponent.ItemBus) copied.getComponent(), view, copied.getTag()));
            }
            return result == null ? copies : result;
        }
    }

    static final class AggregatedInputItemHandler extends IItemHandlerImpl {
        private final PatternAssemblySlot[] slots;
        private final RecipeIO recipe;

        AggregatedInputItemHandler(PatternAssemblySlot[] slots, @Nullable RecipeIO recipe) {
            this.slots = slots;
            this.recipe = recipe;
        }

        private int resolveActiveSlot() { return recipe == null ? -1 : recipe.selected(); }

        @Override
        public int getSlots() {
            return 200;
        }

        @Override
        public IItemHandlerImpl copy() {
            int active = resolveActiveSlot();
            if (active >= 0 && active < PATTERNS) {
                return slots[active].getInputItemHandler().copy();
            }
            return new LongInputItemHandler(new LongItemBuffer());
        }

        @Override
        public IItemHandlerImpl fastCopy() {
            return copy();
        }

        @Nonnull
        @Override
        public net.minecraftforge.items.IItemHandlerModifiable asGUIAccess() {
            return this;
        }

        @Nonnull
        @Override
        public ItemStack getStackInSlot(int slot) {
            int active = resolveActiveSlot();
            if (active >= 0 && active < PATTERNS) {
                return slots[active].getInputItemHandler().getStackInSlot(slot);
            }
            return ItemStack.EMPTY;
        }

        @Nonnull
        @Override
        public ItemStack insertItem(int slot, @Nonnull ItemStack stack, boolean simulate) {
            int active = resolveActiveSlot();
            if (active >= 0 && active < PATTERNS) {
                return slots[active].getInputItemHandler().insertItem(slot, stack, simulate);
            }
            // 无 active slot 时，尝试写入第一个有空间的 slot（用于非配方上下文）
            if (recipe != null) return stack;
            for (PatternAssemblySlot patternSlot : slots) {
                ItemStack remainder = patternSlot.getInputItemHandler().insertItem(slot, stack, simulate);
                if (remainder.isEmpty()) {
                    return ItemStack.EMPTY;
                }
                stack = remainder;
            }
            return stack;
        }

        @Nonnull
        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            int active = resolveActiveSlot();
            if (active >= 0 && active < PATTERNS) {
                return slots[active].getInputItemHandler().extractItem(slot, amount, simulate);
            }
            return ItemStack.EMPTY;
        }

        @Override
        public int getSlotLimit(int slot) {
            return Integer.MAX_VALUE;
        }

        @Override
        public void setStackInSlot(int slot, @Nonnull ItemStack stack) {
            int active = resolveActiveSlot();
            if (active >= 0 && active < PATTERNS) {
                if (MMCEAdditionConfig.debugPatternAssembly) {
                    // 真实消耗/写入的记账日志（副本是独立实例，不会走到这里）
                    LongItemBuffer buf = slots[active].getInputItemBuffer();
                    MMCEAddition.LOGGER.debug(
                            "MEPatternAssembly at {} input write: slot={}, stack={}, bufferNow={}",
                            slots[active].getOwner().getPos(), active, stack, buf.snapshot());
                }
                slots[active].getInputItemHandler().setStackInSlot(slot, stack);
            }
        }

    }

    private static final class AggregatedInputFluidHandler implements IFluidHandler {
        private final PatternAssemblySlot[] slots;
        private final RecipeIO recipe;

        AggregatedInputFluidHandler(PatternAssemblySlot[] slots, @Nullable RecipeIO recipe) {
            this.slots = slots;
            this.recipe = recipe;
        }

        private int resolveActiveSlot() { return recipe == null ? -1 : recipe.selected(); }

        @Override
        public net.minecraftforge.fluids.capability.IFluidTankProperties[] getTankProperties() {
            int active = resolveActiveSlot();
            if (active >= 0 && active < PATTERNS) {
                return slots[active].getInputFluidHandler().getTankProperties();
            }
            return new net.minecraftforge.fluids.capability.IFluidTankProperties[0];
        }

        @Override
        public int fill(FluidStack resource, boolean doFill) {
            int active = resolveActiveSlot();
            if (active >= 0 && active < PATTERNS) {
                return slots[active].getInputFluidHandler().fill(resource, doFill);
            }
            if (recipe != null) return 0;
            for (PatternAssemblySlot patternSlot : slots) {
                int filled = patternSlot.getInputFluidHandler().fill(resource, doFill);
                if (filled > 0) return filled;
            }
            return 0;
        }

        @Nullable
        @Override
        public FluidStack drain(FluidStack resource, boolean doDrain) {
            int active = resolveActiveSlot();
            if (active >= 0 && active < PATTERNS) {
                return slots[active].getInputFluidHandler().drain(resource, doDrain);
            }
            return null;
        }

        @Nullable
        @Override
        public FluidStack drain(int maxDrain, boolean doDrain) {
            int active = resolveActiveSlot();
            if (active >= 0 && active < PATTERNS) {
                return slots[active].getInputFluidHandler().drain(maxDrain, doDrain);
            }
            return null;
        }
    }

    /**
     * 聚合所有 slot 输出的物品 handler。
     * 在检查期会把产物写入当前 active slot 的输出缓冲。
     */
    private static final class AggregatedOutputItemHandler extends IItemHandlerImpl {
        private final PatternAssemblySlot[] slots;
        private final RecipeIO recipe;

        AggregatedOutputItemHandler(PatternAssemblySlot[] slots, @Nullable RecipeIO recipe) {
            this.slots = slots;
            this.recipe = recipe;
        }

        private int resolveActiveSlot() { return recipe == null ? -1 : recipe.selected(); }

        @Override
        public int getSlots() {
            return 200;
        }

        @Override
        public IItemHandlerImpl copy() {
            int active = resolveActiveSlot();
            if (active >= 0 && active < PATTERNS) {
                return slots[active].getOutputItemHandler().copy();
            }
            return new LongBufferItemHandler(new LongItemBuffer());
        }

        @Override
        public IItemHandlerImpl fastCopy() {
            return copy();
        }

        @Nonnull
        @Override
        public net.minecraftforge.items.IItemHandlerModifiable asGUIAccess() {
            return this;
        }

        @Nonnull
        @Override
        public ItemStack getStackInSlot(int slot) {
            int active = resolveActiveSlot();
            if (active >= 0 && active < PATTERNS) {
                return slots[active].getOutputItemHandler().getStackInSlot(slot);
            }
            return ItemStack.EMPTY;
        }

        @Nonnull
        @Override
        public ItemStack insertItem(int slot, @Nonnull ItemStack stack, boolean simulate) {
            if (stack.isEmpty()) {
                return ItemStack.EMPTY;
            }
            int active = resolveActiveSlot();
            if (active >= 0 && active < PATTERNS) {
                return slots[active].getOutputItemHandler().insertItem(slot, stack, simulate);
            }
            for (PatternAssemblySlot patternSlot : slots) {
                ItemStack remainder = patternSlot.getOutputItemHandler().insertItem(slot, stack, simulate);
                if (remainder.isEmpty()) {
                    return ItemStack.EMPTY;
                }
                stack = remainder;
            }
            return stack;
        }

        @Nonnull
        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            // 输出仓不允许外部抽取
            return ItemStack.EMPTY;
        }

        @Override
        public int getSlotLimit(int slot) {
            return Integer.MAX_VALUE;
        }

        @Override
        public void setStackInSlot(int slot, @Nonnull ItemStack stack) {
            int active = resolveActiveSlot();
            if (active >= 0 && active < PATTERNS) {
                if (MMCEAdditionConfig.debugPatternAssembly && !stack.isEmpty()) {
                    // 真实产出写入的记账日志（副本是独立实例，不会走到这里）
                    LongItemBuffer buf = slots[active].getOutputItemBuffer();
                    MMCEAddition.LOGGER.debug(
                            "MEPatternAssembly at {} output write: slot={}, stack={} x{}, bufferNow={}",
                            slots[active].getOwner().getPos(), active, stack.getDisplayName(), stack.getCount(), buf.snapshot());
                }
                slots[active].getOutputItemHandler().setStackInSlot(slot, stack);
                return;
            }
            // MMCE 的 ItemUtils.insertAll 通过 setStackInSlot 落产物；
            // 无法定位槽位时（极端时序）绝不能静默丢弃，回退写入 0 号槽的输出缓冲。
            if (!stack.isEmpty()) {
                if (MMCEAdditionConfig.debugPatternAssembly) {
                    MMCEAddition.LOGGER.debug("MEPatternAssembly at {} output setStackInSlot with no active slot, fallback to slot 0: {} x{}",
                            slots[0].getOwner().getPos(), stack.getDisplayName(), stack.getCount());
                }
                slots[0].getOutputItemHandler().setStackInSlot(slot, stack);
            }
        }

    }

    /**
     * 聚合所有 slot 输出的流体 handler。
     */
    private static final class AggregatedOutputFluidHandler implements IFluidHandler {
        private final PatternAssemblySlot[] slots;
        private final RecipeIO recipe;

        AggregatedOutputFluidHandler(PatternAssemblySlot[] slots, @Nullable RecipeIO recipe) {
            this.slots = slots;
            this.recipe = recipe;
        }

        private int resolveActiveSlot() { return recipe == null ? -1 : recipe.selected(); }

        @Override
        public net.minecraftforge.fluids.capability.IFluidTankProperties[] getTankProperties() {
            int active = resolveActiveSlot();
            if (active >= 0 && active < PATTERNS) {
                return slots[active].getOutputFluidHandler().getTankProperties();
            }
            return new net.minecraftforge.fluids.capability.IFluidTankProperties[0];
        }

        @Override
        public int fill(FluidStack resource, boolean doFill) {
            int active = resolveActiveSlot();
            if (active >= 0 && active < PATTERNS) {
                return slots[active].getOutputFluidHandler().fill(resource, doFill);
            }
            for (PatternAssemblySlot patternSlot : slots) {
                int filled = patternSlot.getOutputFluidHandler().fill(resource, doFill);
                if (filled > 0) return filled;
            }
            return 0;
        }

        @Nullable
        @Override
        public FluidStack drain(FluidStack resource, boolean doDrain) {
            return null;
        }

        @Nullable
        @Override
        public FluidStack drain(int maxDrain, boolean doDrain) {
            return null;
        }
    }

    private static long addReturned(long a, long b) {
        return a > Long.MAX_VALUE - b ? Long.MAX_VALUE : a + b;
    }
}
