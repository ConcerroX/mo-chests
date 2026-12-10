package concerrox.mochests.content.chest

import com.lowdragmc.lowdraglib2.gui.holder.IModularUIHolderMenu
import com.lowdragmc.lowdraglib2.gui.ui.UIElement
import com.lowdragmc.lowdraglib2.gui.ui.data.ScrollDisplay
import com.lowdragmc.lowdraglib2.gui.ui.elements.ItemSlot
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView
import com.lowdragmc.lowdraglib2.gui.ui.elements.inventory.InventorySlots
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEventDispatcher
import com.lowdragmc.lowdraglib2.gui.ui.style.StylesheetManager
import concerrox.mochests.registry.ModMenuTypes
import concerrox.mochests.util.layoutStyle
import concerrox.mochests.util.setContent
import dev.vfyjxf.taffy.style.AlignItems
import dev.vfyjxf.taffy.style.FlexDirection
import dev.vfyjxf.taffy.style.FlexWrap
import net.minecraft.client.Minecraft
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.ContainerLevelAccess
import net.minecraft.world.item.ItemStack
import net.neoforged.neoforge.items.ItemStackHandler

class MoChestBlockMenu(
    containerId: Int, inventory: Inventory, internal val blockEntityPair: Pair<MoChestBlockEntity, MoChestBlockEntity?>
) : AbstractContainerMenu(ModMenuTypes.CHEST.get(), containerId) {

    constructor(containerId: Int, inventory: Inventory, data: RegistryFriendlyByteBuf) : this(
        containerId, inventory, readBlockEntityData(inventory, data)
    )

    companion object {
        private const val ITEM_SLOT_SIZE = 18f
        internal const val SLOT_COUNT_OF_ONE_ROW = 9

        private const val MAX_VISIBLE_ROWS = 10
        private const val MIN_VISIBLE_ROWS = 3
        private const val LABEL_HEIGHT = 9f

        // Carries the landing slot index of a quick move in UIEvent.customData.
        internal const val EVENT_QUICK_MOVE_LANDED = "mo_chests:quickMoveLanded"
        private const val EVENT_QUICK_MOVE_LANDED_TARGET = "mo_chests_chest_scroller"

        // Everything the panel draws outside the scrollable area: its padding, both labels and the
        // player inventory (three rows plus the hotbar and its margin).
        private const val CHROME_HEIGHT =
            7f * 2 + (LABEL_HEIGHT + 2f) + (4f + LABEL_HEIGHT + 2f) + (ITEM_SLOT_SIZE * 4 + 5f)

        private fun visibleRowCount(isClient: Boolean): Int {
            // The menu is built on a dedicated server as well, and that side has no window to measure.
            if (!isClient) return MAX_VISIBLE_ROWS
            val availableHeight = Minecraft.getInstance().window.guiScaledHeight - CHROME_HEIGHT
            return (availableHeight / ITEM_SLOT_SIZE).toInt().coerceIn(MIN_VISIBLE_ROWS, MAX_VISIBLE_ROWS)
        }

        /**
         * Predicts the slot [moveItemStackTo] would fill first, so the view can scroll to it. Mirrors
         * the engine's order: a stack that can merge wins over an empty slot, scanning from the start.
         *
         * @return the slot index within the chest slots, or -1 when nothing would fit.
         */
        private fun predictLandingSlot(handlers: List<ItemStackHandler>, stack: ItemStack): Int {
            var offset = 0
            for (handler in handlers) {
                for (slot in 0..<handler.slots) {
                    val existing = handler.getStackInSlot(slot)
                    val limit = minOf(existing.maxStackSize, handler.getSlotLimit(slot))
                    if (existing.count in 1..<limit && ItemStack.isSameItemSameComponents(existing, stack)) {
                        return offset + slot
                    }
                }
                offset += handler.slots
            }
            offset = 0
            for (handler in handlers) {
                for (slot in 0..<handler.slots) {
                    if (handler.getStackInSlot(slot).isEmpty) return offset + slot
                }
                offset += handler.slots
            }
            return -1
        }

        private fun readBlockEntityData(
            inventory: Inventory, data: RegistryFriendlyByteBuf
        ): Pair<MoChestBlockEntity, MoChestBlockEntity?> {
            val isDouble = data.readBoolean()
            val leftBlockEntity = inventory.player.level().getBlockEntity(data.readBlockPos()) as MoChestBlockEntity
            val rightBlockEntity = if (isDouble) inventory.player.level()
                .getBlockEntity(data.readBlockPos()) as MoChestBlockEntity else null
            return Pair(leftBlockEntity, rightBlockEntity)
        }
    }

    private val leftBlockEntity = blockEntityPair.first
    private val rightBlockEntity = blockEntityPair.second
    private val access = createAccess()

    private fun createAccess(): ContainerLevelAccess {
        val level = leftBlockEntity.level
        return if (level == null || level.isClientSide) ContainerLevelAccess.NULL else ContainerLevelAccess.create(
            level, leftBlockEntity.blockPos
        )
    }

    init {
        val leftItemHandler = leftBlockEntity.itemHandler
        val rightItemHandler = rightBlockEntity?.itemHandler
        val chestMaterial = (leftBlockEntity.blockState.block as MoChestBlock).chestMaterial
        val visibleRows = visibleRowCount(inventory.player.level().isClientSide)

        leftBlockEntity.startOpen(inventory.player)
        rightBlockEntity?.startOpen(inventory.player)

        val title = if (rightBlockEntity != null) {
            if (rightBlockEntity.hasCustomName()) {
                rightBlockEntity.customName
            } else {
                chestMaterial.translationKeyLarge.toComponent()
            }
        } else {
            leftBlockEntity.displayName
        }

        setContent(inventory, StylesheetManager.MC) {
            UIElement().addClass("panel_bg").layoutStyle {
                paddingAll(7f)
                gapAll(0f)
            }.addChildren(
                Label().layoutStyle { marginBottom(2f) }.apply {
                    if (title != null) setText(title)
                    textStyle { it.textShadow(false).textColor(4210752) }
                },
                ScrollerView().apply {
                    setId(EVENT_QUICK_MOVE_LANDED_TARGET)
                    addEventListener(EVENT_QUICK_MOVE_LANDED) { event ->
                        val landingSlot = event.customData as? Int ?: return@addEventListener
                        scrollToLandingSlot(this, landingSlot)
                    }
                    for (i in 0..<leftItemHandler.slots) {
                        addScrollViewChildren(ItemSlot().bind(leftItemHandler, i))
                    }
                    if (rightItemHandler != null) {
                        for (i in 0..<rightItemHandler.slots) {
                            addScrollViewChildren(ItemSlot().bind(rightItemHandler, i))
                        }
                    }
                    // The glass chest only holds a single row, so it never needs a scroll bar.
                    scrollerViewStyle.verticalScrollDisplay(
                        if (chestMaterial == MoChestBlock.ChestMaterial.GLASS) ScrollDisplay.AUTO else ScrollDisplay.ALWAYS
                    )
                    viewPort.layoutStyle { paddingAll(0f) }
                    viewContainer.layoutStyle {
                        // todo: use scroll bar size property
                        maxHeight(ITEM_SLOT_SIZE * visibleRows)
                        width(ITEM_SLOT_SIZE * SLOT_COUNT_OF_ONE_ROW)
                        flexDirection(FlexDirection.ROW)
                        wrap(FlexWrap.WRAP)
                    }
                    verticalScroller {
                        it.layoutStyle {
                            width(14f)
                            marginLeft(4f)
                        }
                        it.scrollContainer.layoutStyle { paddingAll(1f) }
                        it.scrollBar.layoutStyle { height(8f) }
                    }
                },
                Label().layoutStyle {
                    marginTop(4f)
                    marginBottom(2f)
                }.apply {
                    textStyle { it.textShadow(false).textColor(4210752) }
                    setText("Inventory")
                },
                InventorySlots().layoutStyle { alignItems(AlignItems.FLEX_START) },
            )
        }
    }

    private fun scrollToLandingSlot(scroller: ScrollerView, landingSlot: Int) {
        val itemSlot = (this as IModularUIHolderMenu).getItemSlot(slots.getOrNull(landingSlot) ?: return)
            ?: return
        scroller.scrollToChildDelayed(itemSlot)
    }

    private fun dispatchQuickMoveLanded(player: Player, landingSlot: Int) {
        if (!player.level().isClientSide) return
        val root = (this as IModularUIHolderMenu).modularUI?.ui?.rootElement ?: return
        val scroller = root.selectId(EVENT_QUICK_MOVE_LANDED_TARGET, ScrollerView::class.java).findFirst().orElse(null)
            ?: return
        // Purely a client concern: no server listener is registered for it, and it must not go over the wire.
        UIEvent.create(EVENT_QUICK_MOVE_LANDED).apply {
            target = scroller
            customData = landingSlot
        }.let { UIEventDispatcher.dispatchEvent(it, true, true, false) }
    }

    override fun quickMoveStack(
        player: Player, index: Int
    ): ItemStack {
        val slot = slots.getOrNull(index) ?: return ItemStack.EMPTY
        if (!slot.hasItem()) return ItemStack.EMPTY

        val stackInSlot = slot.item
        val copyForReturn = stackInSlot.copy()

        val leftSlots = leftBlockEntity.itemHandler.slots
        val rightSlots = rightBlockEntity?.itemHandler?.slots ?: 0
        val containerSlotCount = leftSlots + rightSlots

        val playerInventoryEnd = containerSlotCount + 36

        // 从箱子 玩家背包
        if (index < containerSlotCount) {
            if (!moveItemStackTo(stackInSlot, containerSlotCount, playerInventoryEnd, true)) {
                return ItemStack.EMPTY
            }
        }
        // 从玩家背包 箱子
        else {
            // Predicted before the move, since the engine only reports whether anything was moved.
            val landingSlot = predictLandingSlot(
                listOfNotNull(leftBlockEntity.itemHandler, rightBlockEntity?.itemHandler),
                stackInSlot.copy()
            )
            if (!moveItemStackTo(stackInSlot, 0, containerSlotCount, false)) {
                return ItemStack.EMPTY
            }
            if (landingSlot >= 0) dispatchQuickMoveLanded(player, landingSlot)
        }
        if (stackInSlot.isEmpty) {
            slot.set(ItemStack.EMPTY)
        } else {
            slot.setChanged()
        }
        if (stackInSlot.count == copyForReturn.count) {
            return ItemStack.EMPTY
        }
        slot.onTake(player, stackInSlot)
        return copyForReturn
    }

    override fun stillValid(p0: Player): Boolean {
        return stillValid(access, p0, leftBlockEntity.blockState.block)
    }

    override fun removed(player: Player) {
        leftBlockEntity.stopOpen(player)
        rightBlockEntity?.stopOpen(player)
        super.removed(player)
    }

}