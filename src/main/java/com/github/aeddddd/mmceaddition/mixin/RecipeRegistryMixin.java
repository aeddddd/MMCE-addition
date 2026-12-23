package com.github.aeddddd.mmceaddition.mixin;

import com.github.aeddddd.mmceaddition.parallel.FakeParallelMigrator;
import com.github.aeddddd.mmceaddition.search.IndexedSearch;
import com.github.aeddddd.mmceaddition.sum.RecipeOutputSummator;
import com.github.aeddddd.mmceaddition.virtual.VirtualParallelManager;
import hellfirepvp.modularmachinery.common.crafting.MachineRecipe;
import hellfirepvp.modularmachinery.common.crafting.RecipeRegistry;
import hellfirepvp.modularmachinery.common.machine.DynamicMachine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = RecipeRegistry.class, remap = false)
public abstract class RecipeRegistryMixin {
    @Inject(method = "getRecipesFor", at = @At("RETURN"), cancellable = true)
    private static void mmceaddition$markSource(DynamicMachine machine, CallbackInfoReturnable<Iterable<MachineRecipe>> cir) {
        cir.setReturnValue(IndexedSearch.markRegistryList(machine, cir.getReturnValue()));
    }

    @Inject(method = {"registerRecipes", "reloadAdapters"}, at = {@At("HEAD"), @At("RETURN")})
    private static void mmceaddition$recipesChanged(CallbackInfo ci) {
        mmceaddition$invalidateRecipes();
    }

    @Inject(method = "clearAllRecipes", at = {@At("HEAD"), @At("RETURN")})
    private void mmceaddition$clearIndex(CallbackInfo ci) {
        mmceaddition$invalidateRecipes();
    }

    /** 适配器可独立替换配方对象，此时机器注册表及结构授权不变。 */
    private static void mmceaddition$invalidateRecipes() {
        IndexedSearch.invalidate();
        FakeParallelMigrator.invalidateRecipes();
        VirtualParallelManager.invalidateRecipes();
        RecipeOutputSummator.onMachinesRegistered();
    }
}
