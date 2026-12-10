package net.griefergames.mcpets.ui

import fr.nocsy.mcpets.data.Pet
import fr.nocsy.mcpets.data.livingpets.PetStats
import net.griefergames.mcpets.displayName
import net.griefergames.mcpets.hasI18nTranslation
import net.griefergames.singularity.ui.framework.UIClickEvent
import net.griefergames.singularity.ui.framework.component.UIItem
import net.griefergames.singularity.ui.library.standard.InventoryUI
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.i18n
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.ItemStack

class PetUIItem(val pet: Pet, val context: InventoryUI) : UIItem() {

    override suspend fun render(previous: ItemStack?): ItemStack {
        val player = viewer.get()
        val active = pet.activeInstanceFor(player)
        val stats = pet.resolveStatsFor(player, active)
        val nickname = pet.resolveNicknameFor(player, active)

        // Reuse upstream buildItem with showStats = false to preserve icon material/model/PDC and
        // configured description lore without appending the English upstream stats block.
        val petItemStack = pet.buildItem(pet.icon?.clone(), false)
        petItemStack.editMeta { meta ->
            val title = if (nickname != null) {
                i18n(
                    "mcpets.inventory.pets.item.name_with_nickname",
                    pet.displayName(true),
                    nickname
                )
            } else {
                pet.displayName(true)
            }
            meta.displayName(title)

            val lore = mutableListOf<Component>()
            lore.addAll(resolveDescriptionLore(meta.lore()))
            lore.add(statusComponent(player, active, stats))

            val currentLevel = stats?.currentLevel
            if (stats != null && currentLevel != null) {
                lore.add(i18n("mcpets.inventory.pets.item.level", currentLevel.levelName))

                val currentHealth = resolveCurrentHealth(active, stats)
                lore.add(
                    i18n(
                        "mcpets.inventory.pets.item.hp",
                        formatWholeNumber(currentHealth),
                        formatWholeNumber(currentLevel.maxHealth)
                    )
                )

                val nextLevel = stats.nextLevel
                val isMaxLevel = nextLevel == null || nextLevel == currentLevel
                if (isMaxLevel) {
                    lore.add(i18n("mcpets.inventory.pets.item.xp_max"))
                } else {
                    lore.add(
                        i18n(
                            "mcpets.inventory.pets.item.xp",
                            formatWholeNumber(stats.experience),
                            formatWholeNumber(nextLevel.expThreshold)
                        )
                    )
                }
            }

            meta.lore(lore)
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ADDITIONAL_TOOLTIP)
        }
        return petItemStack
    }

    override suspend fun onInteract(event: UIClickEvent) {
        PetDetailsUI(pet).withPrevious(context).open(event.whoClicked)
    }

    private fun resolveDescriptionLore(upstreamLore: List<Component>?): List<Component> {
        val descriptionKey = "mcpets.pet.${pet.id.lowercase()}.description"
        if (hasI18nTranslation(descriptionKey)) {
            return listOf(i18n(descriptionKey))
        }
        return upstreamLore.orEmpty().filterNot { line ->
            PlainTextComponentSerializer.plainText()
                .serialize(line)
                .trim()
                .equals(LEGACY_SUMMON_HINT, ignoreCase = true)
        }
    }

    private fun statusComponent(player: Player, active: Pet?, stats: PetStats?): Component {
        return when {
            active != null -> i18n("mcpets.inventory.pets.item.status.active")
            stats != null && stats.isRespawnTimerRunning -> i18n(
                "mcpets.inventory.pets.item.status.respawn_cooldown",
                formatCooldownSeconds(stats.respawnTimer.remainingTime)
            )
            stats != null && stats.isRevokeTimerRunning -> i18n(
                "mcpets.inventory.pets.item.status.revoke_cooldown",
                formatCooldownSeconds(stats.revokeTimer.remainingTime)
            )
            pet.isCheckPermission && pet.permission != null && !player.hasPermission(pet.permission) ->
                i18n("mcpets.inventory.pets.item.status.locked")
            else -> i18n("mcpets.inventory.pets.item.status.available")
        }
    }

    companion object {
        private const val LEGACY_SUMMON_HINT = "Click to summon"
    }
}