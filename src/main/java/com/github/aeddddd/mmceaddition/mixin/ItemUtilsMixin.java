package com.github.aeddddd.mmceaddition.mixin;

import com.github.aeddddd.mmceaddition.util.LongInputItemHandler;
import com.github.aeddddd.mmceaddition.util.SparseItemLookup;
import hellfirepvp.modularmachinery.common.util.ItemUtils;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.items.IItemHandlerModifiable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 只处理本模组的长缓冲与其试算副本，脚本检查器及外部 handler 沿用 MMCE。 */
@Mixin(value = ItemUtils.class, remap = false)
public abstract class ItemUtilsMixin {
    @Inject(method = "findItemsIndexedInInventory(Lnet/minecraftforge/items/IItemHandlerModifiable;Lnet/minecraft/item/ItemStack;ZLnet/minecraft/nbt/NBTTagCompound;)Lit/unimi/dsi/fastutil/ints/Int2ObjectMap;",
            at = @At("HEAD"), cancellable = true, require = 0)
    private static void mmceaddition$items(IItemHandlerModifiable handler, ItemStack match, boolean strict,
                                           NBTTagCompound tag, CallbackInfoReturnable<Int2ObjectMap<ItemStack>> cir) {
        if (handler instanceof LongInputItemHandler && !match.isEmpty()) {
            cir.setReturnValue(SparseItemLookup.find((LongInputItemHandler) handler, match, strict, null, tag));
        }
    }

    @Inject(method = "findItemsIndexedInInventoryOreDict(Lnet/minecraftforge/items/IItemHandlerModifiable;Ljava/lang/String;Lnet/minecraft/nbt/NBTTagCompound;)Lit/unimi/dsi/fastutil/ints/Int2ObjectMap;",
            at = @At("HEAD"), cancellable = true, require = 0)
    private static void mmceaddition$ores(IItemHandlerModifiable handler, String ore, NBTTagCompound tag,
                                          CallbackInfoReturnable<Int2ObjectMap<ItemStack>> cir) {
        if (handler instanceof LongInputItemHandler && ore != null) {
            cir.setReturnValue(SparseItemLookup.find((LongInputItemHandler) handler, null, false, ore, tag));
        }
    }
}
