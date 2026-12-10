package net.griefergames.mcpets.ui

import fr.nocsy.mcpets.data.Pet
import net.griefergames.mcpets.displayName
import net.griefergames.singularity.ui.library.standard.InventoryUI
import net.kyori.adventure.text.i18n

class PetDetailsUI(
    val pet: Pet
) : InventoryUI(
    i18n("mcpets.inventory.pet_details.title", pet.displayName()),
    6
) {

    private val petIconComponent by register(1, 5) {
        pet.buildItem(pet.icon, false).apply {
            this.editMeta {
                it.displayName(pet.displayName(true))
            }
        }
    }



}