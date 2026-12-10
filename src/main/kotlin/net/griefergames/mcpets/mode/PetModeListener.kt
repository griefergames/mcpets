package net.griefergames.mcpets.mode

import fr.nocsy.mcpets.MCPets
import fr.nocsy.mcpets.data.Pet
import fr.nocsy.mcpets.events.PetDamageEvent
import fr.nocsy.mcpets.utils.debug.Debugger
import net.griefergames.mcpets.active.PetAccess
import org.bukkit.Bukkit
import org.bukkit.entity.AreaEffectCloud
import org.bukkit.entity.Entity
import org.bukkit.entity.EvokerFangs
import org.bukkit.entity.Projectile
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.entity.EntityDamageByEntityEvent
import org.bukkit.event.entity.EntityTargetEvent

/**
 * Enforces [PetCombatMode.PASSIVE] by blocking pet targeting and damage dealt by pets.
 */
class PetModeListener(
    private val plugin: MCPets,
    private val modeService: PetModeService,
) : Listener {

    fun start() {
        Bukkit.getPluginManager().registerEvents(this, plugin)
        plugin.logger.info("[MCPets] Pet passive/active mode enforcement enabled.")
    }

    fun stop() {
        HandlerList.unregisterAll(this)
    }

    // Covers both EntityTargetEvent and its subclass EntityTargetLivingEntityEvent.
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onEntityTarget(event: EntityTargetEvent) {
        if (event.target == null) return
        val pet = Pet.getFromEntity(event.entity) ?: return
        if (!modeService.isPassive(pet)) return

        event.isCancelled = true
        event.target = null
        Debugger.send("§7Cancelled target for passive pet §6${PetAccess.id(pet)}§7.")
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onEntityDamageByEntity(event: EntityDamageByEntityEvent) {
        val pet = resolveAttackingPet(event.damager) ?: return
        if (!modeService.isPassive(pet)) return

        event.isCancelled = true
        event.damage = 0.0
        Debugger.send("§7Cancelled damage dealt by passive pet §6${PetAccess.id(pet)}§7.")
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onPetDamage(event: PetDamageEvent) {
        val pet = petOf(event)
        if (!modeService.isPassive(pet)) return

        event.isCancelled = true
        Debugger.send("§7Cancelled PetDamageEvent for passive pet §6${PetAccess.id(pet)}§7.")
    }

    private fun resolveAttackingPet(damager: Entity): Pet? {
        Pet.getFromEntity(damager)?.let { return it }
        if (damager is Projectile) {
            val shooter = damager.shooter
            if (shooter is Entity) {
                Pet.getFromEntity(shooter)?.let { return it }
            }
        }
        if (damager is AreaEffectCloud) {
            val source = damager.source
            if (source is Entity) {
                Pet.getFromEntity(source)?.let { return it }
            }
        }
        if (damager is EvokerFangs) {
            val owner = damager.owner
            if (owner != null) {
                Pet.getFromEntity(owner)?.let { return it }
            }
        }
        return null
    }

    /**
     * [PetDamageEvent.getPet] is Lombok-generated; call reflectively so Kotlin
     * compilation does not depend on APT ordering.
     */
    private fun petOf(event: PetDamageEvent): Pet =
        GET_DAMAGE_PET.invoke(event) as Pet

    companion object {
        private val GET_DAMAGE_PET = PetDamageEvent::class.java.getMethod("getPet")
    }
}
