package net.griefergames.mcpets.ui

import fr.nocsy.mcpets.data.Pet
import net.griefergames.mcpets.displayName
import net.griefergames.singularity.ui.framework.UIClickEvent
import net.griefergames.singularity.ui.framework.component.UIItem
import net.griefergames.singularity.ui.library.standard.InventoryUI
import org.bukkit.inventory.ItemStack

class PetUIItem(val pet: Pet, val context: InventoryUI) : UIItem() {

    override suspend fun render(previous: ItemStack?): ItemStack? {
        val petItemStack = pet.buildItem(pet.icon,true)
        petItemStack.editMeta {
            it.displayName(pet.displayName(true))
        }
        return petItemStack
    }

    override suspend fun onInteract(event: UIClickEvent) {
        PetDetailsUI(pet).withPrevious(context).open(event.whoClicked)
    }

}