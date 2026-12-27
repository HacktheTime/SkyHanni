package at.hannibal2.skyhanni.features.inventory

import at.hannibal2.skyhanni.SkyHanniMod
import at.hannibal2.skyhanni.api.event.HandleEvent
import at.hannibal2.skyhanni.events.GuiKeyPressEvent
import at.hannibal2.skyhanni.skyhannimodule.SkyHanniModule
import at.hannibal2.skyhanni.utils.ChatUtils
import at.hannibal2.skyhanni.utils.ClipboardUtils
import at.hannibal2.skyhanni.utils.InventoryUtils
import at.hannibal2.skyhanni.utils.ItemUtils.cleanName
import at.hannibal2.skyhanni.utils.ItemUtils.getLore
import at.hannibal2.skyhanni.utils.SkyBlockItemModifierUtils.getItemId
import at.hannibal2.skyhanni.utils.KeyboardManager.isKeyClicked
import at.hannibal2.skyhanni.utils.KeyboardManager.isShiftKeyDown
import at.hannibal2.skyhanni.utils.compat.ColoredBlockCompat.Companion.isStainedGlassPane

@SkyHanniModule
object CopyOpenInventory {
    private val config get() = SkyHanniMod.feature.dev

    @HandleEvent(onlyOnSkyblock = true)
    fun onGuiKeyPress(event: GuiKeyPressEvent) {
        if (!config.copyOpenInventoryKeybind.isKeyClicked()) return

        val items = InventoryUtils.getItemsInOpenChestWithNull()
            .filter { !it.item.isEmpty && !it.item.isStainedGlassPane() }
            .sortedBy { it.containerSlot }
        if (items.isEmpty()) {
            ChatUtils.chat("No items to copy from this inventory.")
            return
        }

        val includeComponents = isShiftKeyDown()
        val inventoryText = items.joinToString("\n") { slot ->
            val row = slot.containerSlot / 9 + 1
            val column = slot.containerSlot % 9 + 1
            val stack = slot.item
            val amount = if (stack.count > 1) "${stack.count}x " else ""
            buildString {
                append("r${row}c${column}: $amount${stack.cleanName}")
                append("\n  description:")
                val lore = stack.getLore()
                if (lore.isEmpty()) {
                    append("\n    (none)")
                } else {
                    lore.forEach { append("\n    $it") }
                }

                if (includeComponents) {
                    append("\n  components: ${stack.components}")
                } else {
                    stack.getItemId()?.let { append("\n  item id: $it") }
                }
            }
        }
        ClipboardUtils.copyToClipboard("${InventoryUtils.openInventoryName()}\n\n$inventoryText")
        ChatUtils.chat("Copied ${items.size} inventory items to the clipboard.")
    }
}