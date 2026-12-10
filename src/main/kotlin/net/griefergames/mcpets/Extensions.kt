package net.griefergames.mcpets

import fr.nocsy.mcpets.MCPets
import fr.nocsy.mcpets.data.Pet
import net.griefergames.singularity.i18n.I18nService
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.i18n
import net.kyori.adventure.text.`object`.ObjectContents
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.bukkit.Bukkit

private const val LEGACY_SUMMON_HINT = "Click to summon"

fun petSpriteObject(): Component {
    return Component.`object`(
        ObjectContents.sprite(
            Key.key("minecraft:gui"),
            Key.key("griefergames", "icons/pet_paw")
        )
    )
}

internal fun getI18nService(): I18nService? {
    return runCatching {
        Bukkit.getServer()?.servicesManager
            ?.getRegistration(I18nService::class.java)
            ?.provider
    }.getOrNull()
}

internal fun hasI18nTranslation(key: String): Boolean {
    return runCatching {
        getI18nService()?.getOrNull(null, key) != null
    }.getOrDefault(false)
}

fun Pet.displayName(withSprite: Boolean = false): Component {
    val key = "mcpets.pet.${this.id.lowercase()}.name"
    val name = if (hasI18nTranslation(key)) {
        i18n(key)
    } else {
        this.icon?.itemMeta?.displayName() ?: Component.text(this.id)
    }
    if (withSprite) {
        return petSpriteObject().append(Component.text(" ").append(name))
    }
    return name
}

fun Pet.descriptionLore(upstreamLore: List<Component>? = null): List<Component> {
    val key = "mcpets.pet.${this.id.lowercase()}.description"
    val service = getI18nService()
    val format = runCatching { service?.getOrNull(null, key) }.getOrNull()
    if (format != null) {
        val resolved = runCatching { service?.get(null, key, emptyArray()) }.getOrNull()
            ?: format.toPattern()
        return if (resolved.contains('\n')) {
            resolved.split('\n').map { LegacyComponentSerializer.legacySection().deserialize(it) }
        } else {
            listOf(i18n(key))
        }
    }

    val fallbackLore = upstreamLore ?: this.icon?.itemMeta?.lore().orEmpty()
    return fallbackLore.filterNot { line ->
        PlainTextComponentSerializer.plainText()
            .serialize(line)
            .trim()
            .equals(LEGACY_SUMMON_HINT, ignoreCase = true)
    }
}