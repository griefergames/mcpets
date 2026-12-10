package net.griefergames.mcpets.mode

import fr.nocsy.mcpets.MCPets
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.persistence.PersistentDataType
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Persists per-pet combat mode in the player's PersistentDataContainer.
 * Only non-default (PASSIVE) entries are written; ACTIVE removes the key.
 */
class PetModeStore(
    private val plugin: MCPets,
) {

    private val keyCache = ConcurrentHashMap<String, NamespacedKey>()

    fun getMode(player: Player, petId: String): PetCombatMode {
        val raw = player.persistentDataContainer.get(keyFor(petId), PersistentDataType.STRING)
        return if (raw == VALUE_PASSIVE) PetCombatMode.PASSIVE else PetCombatMode.ACTIVE
    }

    fun setMode(player: Player, petId: String, mode: PetCombatMode) {
        val key = keyFor(petId)
        val pdc = player.persistentDataContainer
        when (mode) {
            PetCombatMode.PASSIVE -> pdc.set(key, PersistentDataType.STRING, VALUE_PASSIVE)
            PetCombatMode.ACTIVE -> pdc.remove(key)
        }
    }

    private fun keyFor(petId: String): NamespacedKey {
        val keyName = pdcKeyName(petId)
        return keyCache.computeIfAbsent(keyName) { NamespacedKey(plugin, it) }
    }

    companion object {
        private const val KEY_PREFIX = "pet_mode."
        private const val VALUE_PASSIVE = "PASSIVE"
        private val INVALID_KEY_CHARS = Regex("[^a-z0-9/._-]")

        internal fun pdcKeyName(petId: String): String {
            val normalized = petId.lowercase(Locale.ROOT)
                .replace(INVALID_KEY_CHARS, "_")
                .ifEmpty { "unknown" }
            return "$KEY_PREFIX$normalized"
        }
    }
}
