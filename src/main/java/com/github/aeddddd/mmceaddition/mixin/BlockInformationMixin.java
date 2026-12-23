package com.github.aeddddd.mmceaddition.mixin;

import com.github.aeddddd.mmceaddition.util.HatchCompatibility;
import hellfirepvp.modularmachinery.common.util.BlockArray;
import hellfirepvp.modularmachinery.common.util.IBlockStateDescriptor;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/** 只放行已启用的仓室替换，其他方块继续执行 MMCE 原生结构检查。 */
@Mixin(value = BlockArray.BlockInformation.class, remap = false)
public class BlockInformationMixin {
    @Shadow(remap = false)
    private List<IBlockStateDescriptor> matchingStates;

    @Inject(method = "matchesState", at = @At("HEAD"), cancellable = true, remap = false)
    private void onMatchesState(World world, BlockPos pos, IBlockState state, CallbackInfoReturnable<Boolean> cir) {
        if (state != null && HatchCompatibility.matches(state.getBlock().getRegistryName(), matchingStates)) {
            cir.setReturnValue(true);
        }
    }
}
