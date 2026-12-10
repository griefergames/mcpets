package net.griefergames.mcpets.ui

import fr.nocsy.mcpets.MCPets
import fr.nocsy.mcpets.data.Pet
import fr.nocsy.mcpets.data.config.GlobalConfig
import fr.nocsy.mcpets.events.PetOwnerInteractEvent
import kotlinx.coroutines.launch
import net.griefergames.mcpets.active.PetAccess
import net.griefergames.mcpets.mcPetsScope
import org.bukkit.Bukkit
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener

/**
 * Intercepts [PetOwnerInteractEvent] on right-click-to-open and replaces the upstream
 * `PetInteractionMenu` / `MountInteractionMenu` with [PetInteractionUI].
 *
 * The OP-only interaction path in upstream `PetListener` does not fire
 * [PetOwnerInteractEvent] and is intentionally left untouched.
 */
class PetInteractionListener(
    private val plugin: MCPets,
) : Listener {

    fun start() {
        Bukkit.getPluginManager().registerEvents(this, plugin)
        plugin.logger.info("[MCPets] GG pet interaction menu enabled.")
    }

    fun stop() {
        HandlerList.unregisterAll(this)
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onPetOwnerInteract(event: PetOwnerInteractEvent) {
        // PetOwnerInteractEvent is also fired by PetListener.fastMount when RightClickToOpen is false.
        if (!GlobalConfig.getInstance().isRightClickToOpen) return

        val pet = petOf(event)
        val ownerUuid = PetAccess.owner(pet) ?: return
        val player = Bukkit.getPlayer(ownerUuid) ?: return
        if (!player.isOnline) return

        event.isCancelled = true

        // Match upstream PetInteractionMenu / MountInteractionMenu: no menu while taming is incomplete.
        if (pet.tamingProgress < 1.0) return

        pet.setLastInteractedWith(player)
        mcPetsScope.launch {
            PetInteractionUI(pet).open(player)
        }
    }

    /**
     * [PetOwnerInteractEvent.getPet] is Lombok-generated; call reflectively so Kotlin
     * compilation does not depend on APT ordering.
     */
    private fun petOf(event: PetOwnerInteractEvent): Pet =
        GET_PET.invoke(event) as Pet

    companion object {
        private val GET_PET = PetOwnerInteractEvent::class.java.getMethod("getPet")
    }
}
