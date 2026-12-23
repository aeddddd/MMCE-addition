package com.github.aeddddd.mmceaddition.block;

import hellfirepvp.modularmachinery.common.block.BlockMachineComponent;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import javax.annotation.Nullable;

/** Forge 1.12 在 harvestBlock 之前调用 removedByPlayer。保留方块到 getDrops 读取完库存。 */
abstract class BlockStoredComponent extends BlockMachineComponent {
    BlockStoredComponent(Material material) { super(material); }

    @Override
    public boolean removedByPlayer(IBlockState state, World world, BlockPos pos, EntityPlayer player, boolean harvest) {
        return harvest || super.removedByPlayer(state, world, pos, player, false);
    }

    @Override
    public void harvestBlock(World world, EntityPlayer player, BlockPos pos, IBlockState state,
                             @Nullable TileEntity tile, ItemStack stack) {
        super.harvestBlock(world, player, pos, state, tile, stack);
        if (world.getBlockState(pos).getBlock() == this && world.getTileEntity(pos) == tile) {
            world.setBlockToAir(pos);
        }
    }

    @Override
    public boolean canSilkHarvest(World world, BlockPos pos, IBlockState state, EntityPlayer player) {
        // 精准采集也必须经过带库存的掉落逻辑。
        return false;
    }
}
