package net.griefergames.mcpets

import fr.nocsy.mcpets.data.Pet
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.i18n
import net.kyori.adventure.text.`object`.ObjectContents

fun petSpriteObject(): Component {
    return Component.`object`(
        ObjectContents.sprite(
            Key.key("minecraft:gui"),
            Key.key("griefergames", "icons/pet_paw")
        )
    )
}
fun Pet.displayName(): Component {
    return i18n("mcpets.pet.${this.id.lowercase()}.name")
}