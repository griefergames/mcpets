package net.griefergames.mcpets.ui

import fr.nocsy.mcpets.data.Pet
import fr.nocsy.mcpets.data.config.Language
import fr.nocsy.mcpets.data.livingpets.PetStats
import fr.nocsy.mcpets.data.sql.PlayerData
import fr.nocsy.mcpets.utils.Utils
import org.bukkit.entity.Player

internal fun Pet.activeInstanceFor(player: Player): Pet? {
    return Pet.getActivePetsForOwner(player.uniqueId)
        .firstOrNull { it.id == id && it.isStillHere() }
}

internal fun Pet.resolveStatsFor(player: Player, active: Pet? = activeInstanceFor(player)): PetStats? {
    if (active?.petStats != null) return active.petStats
    return PetStats.get(id, player.uniqueId) ?: petStats
}

internal fun Pet.resolveNicknameFor(player: Player, active: Pet? = activeInstanceFor(player)): String? {
    val activeName = active?.currentName?.takeIf(::isCustomNickname)
    if (activeName != null) return activeName
    val copyName = currentName?.takeIf(::isCustomNickname)
    if (copyName != null) return copyName
    return PlayerData.get(player.uniqueId)
        ?.mapOfRegisteredNames
        ?.get(id)
        ?.takeIf(::isCustomNickname)
}

private fun isCustomNickname(name: String): Boolean {
    if (name.isBlank()) return false
    val removeTag = Utils.stripColors(Language.TAG_TO_REMOVE_NAME.message)
    return !Utils.stripColors(name).equals(removeTag, ignoreCase = true)
}

internal fun resolveCurrentHealth(active: Pet?, stats: PetStats): Double {
    val liveHealth = active?.activeMob?.entity?.health
    return when {
        liveHealth != null -> liveHealth
        stats.currentHealth == 0.0 && stats.respawnTimer != null && !stats.respawnTimer.isRunning -> stats.respawnHealth
        else -> stats.currentHealth
    }
}

internal fun formatWholeNumber(value: Double): String {
    return value.toInt().toString()
}

internal fun formatCooldownSeconds(seconds: Int): String {
    val clamped = seconds.coerceAtLeast(0)
    val minutes = clamped / 60
    val rem = clamped % 60
    return if (minutes > 0) "${minutes}m ${rem}s" else "${rem}s"
}
