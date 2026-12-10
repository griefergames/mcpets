package net.griefergames.mcpets

import fr.nocsy.mcpets.data.Pet
import net.griefergames.singularity.i18n.I18nService
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.i18n
import net.kyori.adventure.text.`object`.ObjectContents
import org.bukkit.Bukkit

fun petSpriteObject(): Component {
    return Component.`object`(
        ObjectContents.sprite(
            Key.key("minecraft:gui"),
            Key.key("griefergames", "icons/pet_paw")
        )
    )
}

internal fun hasI18nTranslation(key: String): Boolean {
    return runCatching {
        Bukkit.getServer()?.servicesManager
            ?.getRegistration(I18nService::class.java)
            ?.provider
            ?.getOrNull(null, key) != null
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