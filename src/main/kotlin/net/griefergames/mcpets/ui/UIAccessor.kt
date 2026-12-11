package net.griefergames.mcpets.ui

import fr.nocsy.mcpets.data.Pet
import kotlinx.coroutines.launch
import net.griefergames.mcpets.mcPetsScope
import org.bukkit.entity.Player

object UIAccessor {

    fun openPetsMenu(forPlayer: Player) = mcPetsScope.launch {
        PetsMenu(forPlayer).open(forPlayer)
    }

    fun openPetInteractionMenu(forPlayer: Player, pet: Pet) = mcPetsScope.launch {
        PetInteractionUI(pet).open(forPlayer)
    }

}