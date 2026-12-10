package concerrox.mochests.content.chest

import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.core.BlockPos
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.Block

class MoChestBlockItemRenderer : BlockEntityWithoutLevelRenderer(
    Minecraft.getInstance().blockEntityRenderDispatcher, Minecraft.getInstance().entityModels
) {

    // Prototypes are reused across frames, the same way vanilla renders its own block entity items.
    private val prototypes = HashMap<Block, MoChestBlockEntity>()

    override fun renderByItem(
        stack: ItemStack,
        displayContext: ItemDisplayContext,
        poseStack: PoseStack,
        buffer: MultiBufferSource,
        packedLight: Int,
        packedOverlay: Int
    ) {
        val block = (stack.item as BlockItem).block
        if (block is MoChestBlock) {
            val be = prototypes.getOrPut(block) { MoChestBlockEntity(BlockPos.ZERO, block.defaultBlockState()) }
            Minecraft.getInstance().blockEntityRenderDispatcher.renderItem(be, poseStack, buffer, packedLight, packedOverlay)
        }
    }

}