package net.griefergames.mcpets.ui

import fr.nocsy.mcpets.data.Pet
import net.griefergames.mcpets.displayName
import net.griefergames.singularity.ui.framework.component.UIItem
import net.griefergames.singularity.ui.library.standard.InventoryUI
import net.kyori.adventure.text.i18n
import org.bukkit.Material
import org.bukkit.inventory.ItemStack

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

    init {
        for(i in 0..7) {
            register(i+1, 2, PetLevelUIItem(i, this))
        }
    }



    class PetLevelUIItem(
        val slot: Int,
        val context: PetDetailsUI
    ) : UIItem() {

        override suspend fun render(previous: ItemStack?): ItemStack? {
            return ItemStack(Material.EXPERIENCE_BOTTLE)
        }

    }

}