package com.github.aeddddd.mmceaddition.tile;

import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.storage.data.IAEItemStack;
import com.github.aeddddd.mmceaddition.MinecraftBootstrap;
import com.github.aeddddd.mmceaddition.tile.TileMEPatternAssembly.Matcher;
import com.github.aeddddd.mmceaddition.tile.TileMEPatternAssembly.RecipeIO;
import com.github.aeddddd.mmceaddition.tile.slot.PatternAssemblySlot;
import github.kasuminova.mmce.common.itemtype.ChancedIngredientStack;
import hellfirepvp.modularmachinery.common.crafting.MachineRecipe;
import hellfirepvp.modularmachinery.common.crafting.helper.ComponentSelectorTag;
import hellfirepvp.modularmachinery.common.crafting.helper.ProcessingComponent;
import hellfirepvp.modularmachinery.common.crafting.requirement.RequirementIngredientArray;
import hellfirepvp.modularmachinery.common.crafting.requirement.RequirementItem;
import hellfirepvp.modularmachinery.common.machine.IOType;
import hellfirepvp.modularmachinery.common.machine.MachineComponent;
import hellfirepvp.modularmachinery.common.util.ItemUtils;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.items.IItemHandlerModifiable;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class PatternRecipeIOTest extends MinecraftBootstrap {
    @Test void lastPageCannotAliasEarlierSlots() {
        PatternAssemblySlot[] all = new PatternAssemblySlot[TileMEPatternAssembly.PATTERNS];
        for (int i = 0; i < all.length; i++) all[i] = new PatternAssemblySlot(i, null);
        MachineRecipe r = recipe();
        r.addRequirement(new RequirementItem(IOType.OUTPUT, stack(Items.STICK, 1)));
        all[359].setPatternDetails(pattern(stack(Items.STICK, 1)));
        PatternRouting routing = new PatternRouting();
        assertTrue(routing.matches(all, r, 359));
        assertFalse(routing.matches(all, r, 39));
        assertEquals(359, routing.select(all, r));
        routing.record(359, r, "", 1, true, 8);
        assertEquals(0, routing.nextSlot());
        assertTrue(routing.running(359));
        assertFalse(routing.running(39));
    }
    private final PatternAssemblySlot[] slots = {new PatternAssemblySlot(0, null), new PatternAssemblySlot(1, null)};

    private static MachineRecipe recipe() {
        return new MachineRecipe("test", new ResourceLocation("test", "recipe"),
                new ResourceLocation("test", "machine"), 10, 0, false, false);
    }

    private static ICraftingPatternDetails pattern(ItemStack output) {
        ClassLoader loader = PatternRecipeIOTest.class.getClassLoader();
        IAEItemStack ae = (IAEItemStack) Proxy.newProxyInstance(loader, new Class[]{IAEItemStack.class},
                (self, method, args) -> output.copy());
        return (ICraftingPatternDetails) Proxy.newProxyInstance(loader, new Class[]{ICraftingPatternDetails.class},
                (self, method, args) -> new IAEItemStack[]{ae});
    }

    @Test void sameInputsPreferThePatternWithMatchingOutputAndNbt() {
        MachineRecipe recipe = recipe();
        recipe.addRequirement(new RequirementItem(IOType.INPUT, stack(Items.COAL, 1)));
        recipe.addRequirement(new RequirementItem(IOType.OUTPUT, taggedStack(Items.STICK, 2, 10)));
        for (int i = 0; i < 2; i++) {
            slots[i].pushPattern(new ItemStack[]{stack(Items.COAL, 1)});
            slots[i].setPatternDetails(pattern(taggedStack(Items.STICK, i + 1, 1)));
        }
        assertEquals(1, Matcher.select(slots, recipe));
        slots[1].getInputItemHandler().clear();
        // 唯一有料槽的订单产物不符时，绝不能借走其输入。
        assertEquals(1, Matcher.select(slots, recipe));
        slots[0].getInputItemHandler().clear();
        assertEquals(1, Matcher.select(slots, recipe));
    }

    @Test void repeatedInputsShareOneBudgetAndFailuresRotate() {
        MachineRecipe r = recipe();
        r.addRequirement(new RequirementItem(IOType.INPUT, stack(Items.COAL, 2)));
        r.addRequirement(new RequirementItem(IOType.INPUT, stack(Items.COAL, 3)));
        r.addRequirement(new RequirementItem(IOType.OUTPUT, stack(Items.STICK, 1)));
        for (PatternAssemblySlot slot : slots) {
            slot.setPatternDetails(pattern(stack(Items.STICK, 1)));
            slot.pushPattern(new ItemStack[]{stack(Items.COAL, 3)});
            assertFalse(Matcher.hasInputs(slot, r));
            slot.pushPattern(new ItemStack[]{stack(Items.COAL, 2)});
            assertTrue(Matcher.hasInputs(slot, r));
        }
        PatternRouting routes = new PatternRouting();
        assertEquals(0, routes.select(slots, r));
        routes.record(0, r, "missing", 1, false, 8);
        assertEquals(1, routes.select(slots, r));
        slots[1].setPatternDetails(pattern(stack(Items.APPLE, 1)));
        routes.invalidate(1);
        assertEquals(0, routes.select(slots, r));
    }

    @Test void nonConsumedInputsAndIngredientAlternativesStillSelectTheRightSlot() {
        MachineRecipe recipe = recipe();
        RequirementItem presence = new RequirementItem(IOType.INPUT, stack(Items.COAL, 1));
        presence.chance = 0;
        recipe.addRequirement(presence);
        recipe.addRequirement(new RequirementIngredientArray(Arrays.asList(
                new ChancedIngredientStack(stack(Items.DIAMOND, 1)),
                new ChancedIngredientStack(stack(Items.STICK, 2)))));
        slots[0].pushPattern(new ItemStack[]{stack(Items.STICK, 2)});
        assertFalse(Matcher.hasInputs(slots[0], recipe));
        slots[0].pushPattern(new ItemStack[]{stack(Items.COAL, 1)});
        assertTrue(Matcher.hasInputs(slots[0], recipe));
        slots[0].getInputItemHandler().extract(variantOf(Items.STICK), 1);
        assertFalse(Matcher.hasInputs(slots[0], recipe));
    }

    @Test void rotationRequiresAnotherStockedSlotAndClearsOnInvalidation() {
        MachineRecipe r = recipe();
        r.addRequirement(new RequirementItem(IOType.OUTPUT, stack(Items.STICK, 1)));
        for (PatternAssemblySlot s : slots) s.setPatternDetails(pattern(stack(Items.STICK, 1)));
        PatternRouting routes = new PatternRouting();
        routes.bySlot(this, this, Collections.singletonList(r), slots, ignored -> true);
        for (int i = 0; i < 8; i++) {
            routes.record(0, r, "", 1, true, 8);
            assertEquals(8, routes.status(0).maximum);
            assertTrue(routes.running(0));
            routes.finish(0);
        }
        assertFalse(routes.running(0));
        assertFalse(routes.shouldYield(slots));
        slots[1].pushPattern(new ItemStack[]{stack(Items.COAL, 1)});
        assertTrue(routes.shouldYield(slots));
        assertFalse(routes.shouldYield(slots));
        assertSame(r, routes.preferred(0));
        routes.invalidate(0);
        assertNull(routes.preferred(0));
    }

    @Test void interleavedRecipesKeepTheirOwnSlotAfterInputIsConsumed() {
        slots[0].pushPattern(new ItemStack[]{stack(Items.COAL, 3)});
        slots[1].pushPattern(new ItemStack[]{stack(Items.STICK, 5)});
        slots[1].getInputFluidHandler().fill(new FluidStack(FluidRegistry.WATER, 500), true);
        AtomicInteger calls = new AtomicInteger();
        RecipeIO a = new RecipeIO(slots, () -> {
            calls.incrementAndGet();
            return slots[1].getInputItemBuffer().isEmpty() ? 0 : 1;
        });
        RecipeIO b = new RecipeIO(slots, () -> 0);
        assertEquals(5, CompletableFuture.supplyAsync(() -> a.itemsIn.fastCopy().getStackInSlot(0).getCount()).join());
        assertEquals(3, b.itemsIn.copy().getStackInSlot(0).getCount());
        a.itemsIn.setStackInSlot(0, ItemStack.EMPTY);
        assertEquals(500, a.fluidsIn.drain(new FluidStack(FluidRegistry.WATER, 500), true).amount);
        assertEquals(3, b.itemsIn.extractItem(0, 64, false).getCount());
        b.itemsOut.insertItem(0, stack(Items.DIAMOND, 2), false);
        a.itemsOut.setStackInSlot(0, stack(Items.APPLE, 6));
        a.fluidsOut.fill(new FluidStack(FluidRegistry.LAVA, 100), true);
        assertEquals(1, calls.get());
        assertEquals(2, slots[0].getOutputItemBuffer().getAmount(variantOf(Items.DIAMOND)));
        assertEquals(0, slots[0].getOutputItemBuffer().getAmount(variantOf(Items.APPLE)));
        assertEquals(6, slots[1].getOutputItemBuffer().getAmount(variantOf(Items.APPLE)));
        assertEquals(100, slots[1].getOutputFluidBuffer().getAmount(FluidRegistry.LAVA));
        assertTrue(slots[0].getOutputFluidBuffer().isEmpty());
    }

    @Test void failedCheckAndRestartCannotReuseAnotherContextsSelection() {
        AtomicInteger next = new AtomicInteger(-1);
        RecipeIO failed = new RecipeIO(slots, next::get);
        RecipeIO running = new RecipeIO(slots, () -> 1);
        slots[1].pushPattern(new ItemStack[]{stack(Items.COAL, 7)});
        assertTrue(failed.itemsIn.getStackInSlot(0).isEmpty());
        next.set(1);
        assertEquals(7, running.itemsIn.getStackInSlot(0).getCount());
        assertTrue(failed.itemsIn.extractItem(0, 1, false).isEmpty());
        assertEquals(1, failed.itemsIn.insertItem(0, stack(Items.STICK, 1), false).getCount());
        assertEquals(0, failed.fluidsIn.fill(new FluidStack(FluidRegistry.WATER, 100), true));
        failed.reset();
        assertEquals(7, failed.itemsIn.getStackInSlot(0).getCount());
        next.set(0);
        failed.reset();
        assertTrue(failed.itemsIn.getStackInSlot(0).isEmpty());
        assertEquals(7, running.itemsIn.getStackInSlot(0).getCount());
    }

    @Test void catalystCannotFundOrdinaryItemRequirements() {
        slots[0].setCatalyst(0, stack(Items.COAL, 4));
        slots[1].setCatalyst(0, stack(Items.DIAMOND, 32));
        slots[1].pushPattern(new ItemStack[]{stack(Items.DIAMOND, 1)});
        RecipeIO io = new RecipeIO(slots, () -> 1);
        MachineComponent.ItemBus bus = new MachineComponent.ItemBus(IOType.INPUT) {
            @Override public IItemHandlerModifiable getContainerProvider() { return io.itemsIn; }
        };
        ComponentSelectorTag tag = new ComponentSelectorTag("input");
        List<ProcessingComponent<?>> original = Collections.singletonList(new ProcessingComponent<>(bus, io.itemsIn, tag));
        List<ProcessingComponent<?>> copied = ItemUtils.copyItemHandlerComponents(original);
        List<ProcessingComponent<?>> withCatalysts = RecipeIO.catalystView(original, copied);
        assertSame(tag, withCatalysts.get(0).getTag());
        IItemHandlerModifiable normal = (IItemHandlerModifiable) copied.get(0).getProvidedComponent();
        IItemHandlerModifiable special = (IItemHandlerModifiable) withCatalysts.get(0).getProvidedComponent();
        assertEquals(200, normal.getSlots());
        assertEquals(201, special.getSlots());
        assertSame(Items.DIAMOND, special.getStackInSlot(200).getItem());
        assertEquals(1, special.getStackInSlot(200).getCount());
        special.setStackInSlot(0, ItemStack.EMPTY);
        special.setStackInSlot(200, ItemStack.EMPTY);
        assertEquals(1, normal.getStackInSlot(0).getCount());
        assertEquals(1, io.itemsIn.getStackInSlot(0).getCount());
        assertEquals(32, slots[1].getCatalyst(0).getCount());
    }
}
