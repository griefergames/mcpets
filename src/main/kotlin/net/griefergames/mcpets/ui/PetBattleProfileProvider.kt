package net.griefergames.mcpets.ui

import fr.nocsy.mcpets.data.Pet
import net.kyori.adventure.text.Component
import org.bukkit.Material
import org.bukkit.entity.Player

enum class PetBattleSlot {
    TYPE,
    BATTLE_LEVEL,
    RANK,
    TEAM,
    ABILITY_1,
    ABILITY_2,
    ABILITY_3,
    ROLE
}

data class PetBattleSlotDisplay(
    val material: Material,
    val title: Component,
    val lore: List<Component>,
    val locked: Boolean = false
)

interface PetBattleProfileProvider {
    fun getSlotDisplay(player: Player, pet: Pet, slot: PetBattleSlot): PetBattleSlotDisplay?
}

object NoOpPetBattleProfileProvider : PetBattleProfileProvider {
    override fun getSlotDisplay(player: Player, pet: Pet, slot: PetBattleSlot): PetBattleSlotDisplay? = null
}
