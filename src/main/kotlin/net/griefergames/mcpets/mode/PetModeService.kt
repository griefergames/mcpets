package net.griefergames.mcpets.mode

import fr.nocsy.mcpets.data.Pet
import net.griefergames.mcpets.active.PetAccess
import org.bukkit.Bukkit
import org.bukkit.entity.Mob
import org.bukkit.entity.Player

class PetModeService(
    private val store: PetModeStore,
) {

    fun getMode(player: Player, petId: String): PetCombatMode {
        return store.getMode(player, petId)
    }

    fun isPassive(player: Player, petId: String): Boolean {
        return getMode(player, petId) == PetCombatMode.PASSIVE
    }

    fun isPassive(pet: Pet): Boolean {
        val ownerUuid = PetAccess.owner(pet) ?: return false
        val owner = Bukkit.getPlayer(ownerUuid) ?: return false
        return isPassive(owner, PetAccess.id(pet))
    }

    fun setMode(player: Player, petId: String, mode: PetCombatMode) {
        store.setMode(player, petId, mode)
        if (mode == PetCombatMode.PASSIVE) {
            clearActiveTargets(player, petId)
        }
    }

    fun toggleMode(player: Player, petId: String): PetCombatMode {
        val next = getMode(player, petId).toggled()
        setMode(player, petId, next)
        return next
    }

    fun clearActiveTargets(player: Player, petId: String) {
        for (activePet in Pet.getActivePetsForOwner(player.uniqueId)) {
            if (PetAccess.id(activePet) != petId) continue
            clearTarget(activePet)
        }
    }

    fun clearTarget(pet: Pet) {
        val bukkitEntity = PetAccess.activeMob(pet)?.entity?.bukkitEntity ?: return
        if (bukkitEntity is Mob) {
            bukkitEntity.target = null
        }
    }
}
