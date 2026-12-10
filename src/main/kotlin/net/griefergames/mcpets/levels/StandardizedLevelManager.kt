package net.griefergames.mcpets.levels

import fr.nocsy.mcpets.MCPets
import fr.nocsy.mcpets.data.Pet
import fr.nocsy.mcpets.data.livingpets.PetLevel
import fr.nocsy.mcpets.data.livingpets.PetStats
import fr.nocsy.mcpets.events.PetGainExperienceEvent
import fr.nocsy.mcpets.events.PetSpawnEvent
import net.griefergames.mcpets.active.PetAccess
import org.bukkit.Bukkit
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import java.util.Collections
import java.util.IdentityHashMap
import java.util.UUID

/**
 * Standardizes XP thresholds across all pets, injects neutral levels for pets without YAML
 * `Levels`, and enforces the global level cap and XP clamp.
 */
class StandardizedLevelManager(
    private val plugin: MCPets,
) : Listener {

    @Volatile
    private var config: StandardizedLevelsConfig = StandardizedLevelsConfig(
        levelCap = StandardizedLevelsConfig.DEFAULT_LEVEL_CAP,
        xpBase = StandardizedLevelsConfig.DEFAULT_XP_BASE,
        xpGrowth = StandardizedLevelsConfig.DEFAULT_XP_GROWTH,
        levelName = StandardizedLevelsConfig.DEFAULT_LEVEL_NAME,
    )

    fun start() {
        Bukkit.getPluginManager().registerEvents(this, plugin)
    }

    fun stop() {
        HandlerList.unregisterAll(this)
    }

    /**
     * Called synchronously right after [fr.nocsy.mcpets.data.config.PetConfig.loadPets] on startup
     * and `/mcpets reload` (before async PlayerData deserialization starts).
     */
    fun onPetsLoaded() {
        val cfg = StandardizedLevelsConfig.load(plugin)
        config = cfg

        var customCount = 0
        var neutralCount = 0
        for (pet in PetAccess.objectPets()) {
            if (standardizePet(pet, cfg)) {
                customCount++
            } else {
                neutralCount++
            }
        }

        plugin.logger.info(
            "[MCPets] Standardized levels for ${customCount + neutralCount} pets " +
                "($customCount with custom Levels, $neutralCount neutral injected, " +
                "cap=${cfg.levelCap}, capThreshold=${cfg.capThreshold.toLong()}).",
        )

        reconcileAllOnline(cfg)
    }

    /**
     * Called on the main thread after async `PlayerData.initAll()` finishes on startup / reload.
     */
    fun onPlayerDataLoaded() {
        reconcileAllOnline(config)
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onGainExperience(event: PetGainExperienceEvent) {
        val pet = event.pet ?: return
        val owner = PetAccess.owner(pet)
        val stats = pet.petStats ?: owner?.let { PetStats.get(PetAccess.id(pet), it) } ?: return
        val levels = pet.petLevels?.takeIf { it.isNotEmpty() } ?: return

        val maxThreshold = minOf(config.capThreshold, levels.last().expThreshold)
        val currentExp = stats.experience

        if (currentExp >= maxThreshold) {
            event.isCancelled = true
            return
        }

        val gain = event.experience
        if (!gain.isFinite()) {
            event.isCancelled = true
            return
        }
        if (gain > 0.0 && currentExp + gain > maxThreshold) {
            event.experience = (maxThreshold - currentExp).coerceAtLeast(0.0)
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    fun onPetSpawn(event: PetSpawnEvent) {
        val pet = PetAccess.spawnPet(event) ?: return
        reconcilePet(pet, config)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onPlayerJoin(event: PlayerJoinEvent) {
        val uuid = event.player.uniqueId
        // Run after upstream DatabaseRefreshListener / PetListener (20L) reload player stats.
        Bukkit.getScheduler().runTaskLater(plugin, Runnable {
            if (Bukkit.getPlayer(uuid) == null) return@Runnable
            reconcilePlayer(uuid, config)
        }, JOIN_RECONCILE_DELAY_TICKS)
    }

    /**
     * Returns `true` if the pet had YAML `Levels`, `false` if neutral levels were injected.
     */
    private fun standardizePet(pet: Pet, cfg: StandardizedLevelsConfig): Boolean {
        val existing = pet.petLevels
        if (!existing.isNullOrEmpty()) {
            val capped = existing.take(cfg.levelCap)
            val standardized = ArrayList<PetLevel>(capped.size)
            for ((index, original) in capped.withIndex()) {
                val levelNumber = index + 1
                standardized.add(
                    PetLevel(
                        pet,
                        original.levelId,
                        original.evolutionId,
                        original.delayBeforeEvolution,
                        original.isRemovePrevious,
                        original.maxHealth,
                        original.regeneration,
                        original.flatResistanceModifier,
                        original.flatDamageModifier,
                        original.flatPower,
                        original.respawnCooldown,
                        original.revokeCooldown,
                        original.inventoryExtension,
                        cfg.formatLevelName(levelNumber, original.levelName),
                        cfg.thresholdForLevel(levelNumber),
                        original.announcement,
                        original.announcementType,
                        original.mythicSkill,
                    ),
                )
            }
            pet.petLevels = standardized
            return true
        }

        val neutral = ArrayList<PetLevel>(cfg.levelCap)
        for (levelNumber in 1..cfg.levelCap) {
            neutral.add(
                PetLevel(
                    pet,
                    "lvl$levelNumber",
                    null,
                    0,
                    false,
                    NEUTRAL_MAX_HEALTH,
                    NEUTRAL_REGENERATION,
                    NEUTRAL_MODIFIER,
                    NEUTRAL_MODIFIER,
                    NEUTRAL_MODIFIER,
                    NEUTRAL_RESPAWN_COOLDOWN,
                    NEUTRAL_REVOKE_COOLDOWN,
                    NEUTRAL_INVENTORY_EXTENSION,
                    cfg.formatLevelName(levelNumber, null),
                    cfg.thresholdForLevel(levelNumber),
                    null,
                    null,
                    null,
                ),
            )
        }
        pet.petLevels = neutral
        return false
    }

    private fun reconcileAllOnline(cfg: StandardizedLevelsConfig) {
        val seenStats: MutableSet<PetStats> = Collections.newSetFromMap(IdentityHashMap())

        for (pets in PetAccess.activePets().values) {
            if (pets == null) continue
            for (pet in ArrayList(pets)) {
                if (pet == null) continue
                reconcilePet(pet, cfg, seenStats)
            }
        }

        for (player in Bukkit.getOnlinePlayers()) {
            reconcilePlayerStats(player.uniqueId, cfg, seenStats)
        }
    }

    private fun reconcilePlayer(uuid: UUID, cfg: StandardizedLevelsConfig) {
        val seenStats: MutableSet<PetStats> = Collections.newSetFromMap(IdentityHashMap())
        for (pet in ArrayList(Pet.getActivePetsForOwner(uuid))) {
            if (pet == null) continue
            reconcilePet(pet, cfg, seenStats)
        }
        reconcilePlayerStats(uuid, cfg, seenStats)
    }

    private fun reconcilePlayerStats(
        uuid: UUID,
        cfg: StandardizedLevelsConfig,
        seenStats: MutableSet<PetStats>,
    ) {
        for (stats in PetStats.getPetStats(uuid)) {
            if (stats != null && seenStats.add(stats)) {
                reconcileStats(stats, cfg)
            }
        }
    }

    private fun reconcilePet(
        pet: Pet,
        cfg: StandardizedLevelsConfig,
        seenStats: MutableSet<PetStats>? = null,
    ) {
        val template = Pet.getFromId(PetAccess.id(pet))
        val levels = template?.petLevels?.takeIf { it.isNotEmpty() }
        if (levels != null) {
            pet.petLevels = levels
        }

        val stats = pet.petStats ?: return
        if (seenStats == null || seenStats.add(stats)) {
            reconcileStats(stats, cfg)
        }
    }

    private fun reconcileStats(stats: PetStats, cfg: StandardizedLevelsConfig) {
        val statsPet = stats.pet ?: return
        val template = Pet.getFromId(PetAccess.id(statsPet)) ?: return
        val levels = template.petLevels?.takeIf { it.isNotEmpty() } ?: return

        statsPet.petLevels = levels

        val maxThreshold = minOf(cfg.capThreshold, levels.last().expThreshold)
        val clampedExp = stats.experience.coerceIn(0.0, maxThreshold)
        val resolvedLevel = levels.lastOrNull { it.expThreshold <= clampedExp } ?: levels.first()

        val needsUpdate = stats.currentLevel !== resolvedLevel || stats.experience != clampedExp
        if (needsUpdate) {
            val clampedHealth = stats.currentHealth.coerceAtMost(resolvedLevel.maxHealth)
            stats.setStats(clampedExp, clampedHealth, resolvedLevel)
        }
    }

    companion object {
        // Neutral stats mirroring upstream behavior when petStats == null:
        // no regeneration timer (<= 0), 1.0x modifiers/power, 0 inventory extension, 0s cooldowns.
        private const val NEUTRAL_MAX_HEALTH = 20.0
        private const val NEUTRAL_REGENERATION = 0.0
        private const val NEUTRAL_MODIFIER = 1.0
        private const val NEUTRAL_RESPAWN_COOLDOWN = 0
        private const val NEUTRAL_REVOKE_COOLDOWN = 0
        private const val NEUTRAL_INVENTORY_EXTENSION = 0

        private const val JOIN_RECONCILE_DELAY_TICKS = 30L
    }
}
