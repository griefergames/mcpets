package net.griefergames.mcpets.ui

import fr.nocsy.mcpets.data.Category
import fr.nocsy.mcpets.data.Pet
import fr.nocsy.mcpets.data.PetSkin
import fr.nocsy.mcpets.data.config.GlobalConfig
import fr.nocsy.mcpets.data.livingpets.PetLevel
import fr.nocsy.mcpets.data.livingpets.PetStats
import fr.nocsy.mcpets.data.sql.PlayerData
import fr.nocsy.mcpets.listeners.PetInteractionMenuListener
import io.papermc.paper.datacomponent.DataComponentTypes
import net.griefergames.mcpets.displayName
import net.griefergames.mcpets.mode.PetCombatMode
import net.griefergames.mcpets.petModeService
import net.griefergames.singularity.resourcepack.extension.setCustomModelData
import net.griefergames.singularity.ui.bukkitThread
import net.griefergames.singularity.ui.framework.UIClickEvent
import net.griefergames.singularity.ui.framework.component.UIItem
import net.griefergames.singularity.ui.library.standard.InventoryUI
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.i18n
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.ItemStack
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

class PetDetailsUI(
    val pet: Pet,
    private val battleProfileProvider: PetBattleProfileProvider = NoOpPetBattleProfileProvider
) : InventoryUI(
    title = i18n("mcpets.inventory.pet_details.title", pet.displayName()),
    rowCount = 6
) {

    init {
        // Row 1: Pet header (col 5)
        register(5, 1, PetHeaderItem(this))

        // Row 2: XP bar (cols 2..8, 7 segments)
        for (segment in 0 until XP_SEGMENTS) {
            register(segment + 2, 2, XpBarSegmentItem(segment, this))
        }

        // Row 3, cols 1..4: MCPets combat/level stats
        register(1, 3, HealthStatItem(this))
        register(2, 3, ModifierStatItem(ModifierStatType.DAMAGE, this))
        register(3, 3, ModifierStatItem(ModifierStatType.RESISTANCE, this))
        register(4, 3, ModifierStatItem(ModifierStatType.POWER, this))

        // Row 4, cols 1..4: MCPets utility info & mode toggle
        register(1, 4, CooldownInfoItem(this))
        register(2, 4, InventoryInfoItem(this))
        register(3, 4, RideInfoItem(this))
        register(4, 4, PetModeToggleItem(this))

        // Row 3 & Row 4, cols 6..9: Battle profile placeholders
        register(6, 3, BattleSlotItem(PetBattleSlot.TYPE, this))
        register(7, 3, BattleSlotItem(PetBattleSlot.BATTLE_LEVEL, this))
        register(8, 3, BattleSlotItem(PetBattleSlot.RANK, this))
        register(9, 3, BattleSlotItem(PetBattleSlot.TEAM, this))
        register(6, 4, BattleSlotItem(PetBattleSlot.ABILITY_1, this))
        register(7, 4, BattleSlotItem(PetBattleSlot.ABILITY_2, this))
        register(8, 4, BattleSlotItem(PetBattleSlot.ABILITY_3, this))
        register(9, 4, BattleSlotItem(PetBattleSlot.ROLE, this))

        // Row 5: intentionally empty (decor)

        // Row 6: col 1 is InventoryUI's built-in BackButton
        register(2, 6, SkinsButtonItem(this))
        register(6, 6, RenameButtonItem(this))
        register(7, 6, SummonRecallButtonItem(this))
        register(8, 6, PetBagButtonItem(this))
        register(9, 6, CloseButtonItem())
    }

    internal fun activeInstance(player: Player): Pet? {
        return Pet.getActivePetsForOwner(player.uniqueId)
            .firstOrNull { it.id == pet.id && it.isStillHere() }
    }

    internal fun resolveStats(player: Player): PetStats? {
        val active = activeInstance(player)
        if (active?.petStats != null) return active.petStats
        return PetStats.get(pet.id, player.uniqueId) ?: pet.petStats
    }

    internal fun resolveNickname(player: Player, active: Pet?): String? {
        val activeName = active?.currentName?.takeIf { it.isNotBlank() }
        if (activeName != null) return activeName
        val copyName = pet.currentName?.takeIf { it.isNotBlank() }
        if (copyName != null) return copyName
        return PlayerData.get(player.uniqueId)
            ?.mapOfRegisteredNames
            ?.get(pet.id)
            ?.takeIf { it.isNotBlank() }
    }

    internal fun effectiveInventorySize(active: Pet?, stats: PetStats?): Int {
        if (active != null) return active.inventorySize
        val raw = stats?.extendedInventorySize ?: pet.defaultInventorySize
        if (raw <= 0) return 0
        return roundUpInventorySize(raw)
    }

    internal fun inventorySizeForLevel(level: PetLevel): Int {
        val raw = pet.defaultInventorySize + level.inventoryExtension
        if (raw <= 0) return 0
        return roundUpInventorySize(raw)
    }

    internal suspend fun toggleSummon(player: Player) {
        bukkitThread<Unit> {
            val active = activeInstance(player)
            if (active != null && active.isStillHere()) {
                PetInteractionMenuListener.revoke(player, active)
            } else {
                pet.copy().spawnWithMessage(player)
            }
        }
        update(true)
    }

    internal fun resolveMode(player: Player): PetCombatMode {
        return petModeService?.getMode(player, pet.id) ?: PetCombatMode.ACTIVE
    }

    internal suspend fun toggleMode(player: Player) {
        val service = petModeService ?: return
        bukkitThread<Unit> {
            service.toggleMode(player, pet.id)
        }
        update(true)
    }

    internal fun battleDisplay(player: Player, slot: PetBattleSlot): PetBattleSlotDisplay? {
        return battleProfileProvider.getSlotDisplay(player, pet, slot)
    }

    // --- Row 1: Pet Header ---

    private class PetHeaderItem(private val context: PetDetailsUI) : UIItem() {
        override suspend fun render(previous: ItemStack?): ItemStack {
            val player = viewer.get()
            val active = context.activeInstance(player)
            val stats = context.resolveStats(player)
            val nickname = context.resolveNickname(player, active)

            val baseStack = context.pet.buildItem(context.pet.icon, true)
            baseStack.editMeta { meta ->
                val title = if (nickname != null) {
                    i18n(
                        "mcpets.inventory.pet_details.header.name_with_nickname",
                        context.pet.displayName(true),
                        nickname
                    )
                } else {
                    context.pet.displayName(true)
                }
                meta.displayName(title)

                val lore = mutableListOf<Component>()
                stats?.currentLevel?.let { level ->
                    lore.add(i18n("mcpets.inventory.pet_details.header.level", level.levelName))
                }
                lore.add(statusComponent(active, stats))
                lore.add(Component.empty())
                lore.add(
                    if (active != null) {
                        i18n("mcpets.inventory.pet_details.header.action.recall")
                    } else {
                        i18n("mcpets.inventory.pet_details.header.action.summon")
                    }
                )
                meta.lore(lore)
                meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES)
            }
            return baseStack
        }

        override suspend fun onInteract(event: UIClickEvent) {
            context.toggleSummon(event.whoClicked)
        }

        override fun getInteractSound(): String = CLICK_SOUND

        private fun statusComponent(active: Pet?, stats: PetStats?): Component {
            return when {
                active != null -> i18n("mcpets.inventory.pet_details.header.status.active")
                stats != null && stats.isRespawnTimerRunning -> i18n(
                    "mcpets.inventory.pet_details.header.status.respawn_cooldown",
                    formatSeconds(stats.respawnTimer.remainingTime)
                )
                stats != null && stats.isRevokeTimerRunning -> i18n(
                    "mcpets.inventory.pet_details.header.status.revoke_cooldown",
                    formatSeconds(stats.revokeTimer.remainingTime)
                )
                else -> i18n("mcpets.inventory.pet_details.header.status.inactive")
            }
        }
    }

    // --- Row 2: XP Bar ---

    private class XpBarSegmentItem(
        private val segmentIndex: Int,
        private val context: PetDetailsUI
    ) : UIItem() {
        override suspend fun render(previous: ItemStack?): ItemStack? {
            val player = viewer.get()
            val stats = context.resolveStats(player) ?: return null
            val currentLevel = stats.currentLevel ?: return null
            val nextLevel = stats.nextLevel
            val isMaxLevel = nextLevel == null || nextLevel == currentLevel

            if (isMaxLevel) {
                return buildXpSegmentIcon(
                    segmentIndex = segmentIndex,
                    fillPercent = 100,
                    title = i18n("mcpets.inventory.pet_details.xp.title_max"),
                    lore = listOf(
                        i18n("mcpets.inventory.pet_details.xp.level", currentLevel.levelName),
                        i18n("mcpets.inventory.pet_details.xp.max_level"),
                        i18n("mcpets.inventory.pet_details.xp.total", formatNumber(stats.experience))
                    )
                )
            }

            val currentThreshold = currentLevel.expThreshold
            val nextThreshold = nextLevel.expThreshold
            val progress = calculateXpProgress(stats.experience, currentThreshold, nextThreshold)
            val fillPercent = calculateXpSegmentFill(segmentIndex, progress)
            val percent = (progress * 100.0).roundToInt().coerceIn(0, 100)
            val remaining = (nextThreshold - stats.experience).coerceAtLeast(0.0)

            return buildXpSegmentIcon(
                segmentIndex = segmentIndex,
                fillPercent = fillPercent,
                title = i18n("mcpets.inventory.pet_details.xp.title", percent),
                lore = listOf(
                    i18n("mcpets.inventory.pet_details.xp.level_progress", currentLevel.levelName, nextLevel.levelName),
                    i18n(
                        "mcpets.inventory.pet_details.xp.numbers",
                        formatNumber(stats.experience),
                        formatNumber(nextThreshold)
                    ),
                    i18n("mcpets.inventory.pet_details.xp.remaining", formatNumber(remaining))
                )
            )
        }
    }

    // --- Row 3, Cols 1-4: MCPets Stats ---

    private class HealthStatItem(private val context: PetDetailsUI) : UIItem() {
        override suspend fun render(previous: ItemStack?): ItemStack {
            val player = viewer.get()
            val active = context.activeInstance(player)
            val stats = context.resolveStats(player)
            val lore = mutableListOf<Component>()

            if (stats != null && stats.currentLevel != null) {
                val currentLevel = stats.currentLevel
                val nextLevel = stats.nextLevel
                val hasNext = nextLevel != null && nextLevel != currentLevel

                val liveHealth = active?.activeMob?.entity?.health
                val currentHealth = when {
                    liveHealth != null -> liveHealth
                    stats.currentHealth == 0.0 && stats.respawnTimer != null && !stats.respawnTimer.isRunning -> stats.respawnHealth
                    else -> stats.currentHealth
                }

                lore.add(
                    i18n(
                        "mcpets.inventory.pet_details.stats.hp.current",
                        formatNumber(currentHealth),
                        formatNumber(currentLevel.maxHealth)
                    )
                )
                if (hasNext) {
                    lore.add(
                        i18n(
                            "mcpets.inventory.pet_details.stats.hp.max_next",
                            formatNumber(currentLevel.maxHealth),
                            formatNumber(nextLevel.maxHealth)
                        )
                    )
                    lore.add(
                        i18n(
                            "mcpets.inventory.pet_details.stats.hp.regen_next",
                            formatDecimal(currentLevel.regeneration),
                            formatDecimal(nextLevel.regeneration)
                        )
                    )
                } else {
                    lore.add(
                        i18n(
                            "mcpets.inventory.pet_details.stats.hp.regen",
                            formatDecimal(currentLevel.regeneration)
                        )
                    )
                    lore.add(i18n("mcpets.inventory.pet_details.stats.max_level"))
                }
            } else {
                val liveEntity = active?.activeMob?.entity
                if (liveEntity != null) {
                    lore.add(
                        i18n(
                            "mcpets.inventory.pet_details.stats.hp.current",
                            formatNumber(liveEntity.health),
                            formatNumber(liveEntity.maxHealth)
                        )
                    )
                }
                lore.add(i18n("mcpets.inventory.pet_details.stats.no_levels"))
            }

            return buildIcon(
                Material.APPLE,
                i18n("mcpets.inventory.pet_details.stats.hp.title"),
                lore
            )
        }
    }

    private enum class ModifierStatType(
        val material: Material,
        val keyPrefix: String,
        val flatExtractor: (PetLevel) -> Double,
        val effectiveExtractor: (PetStats) -> Double
    ) {
        DAMAGE(
            Material.IRON_SWORD,
            "mcpets.inventory.pet_details.stats.dmg",
            { it.flatDamageModifier },
            { it.damageModifier }
        ),
        RESISTANCE(
            Material.SHIELD,
            "mcpets.inventory.pet_details.stats.res",
            { it.flatResistanceModifier },
            { it.resistanceModifier }
        ),
        POWER(
            Material.EMERALD,
            "mcpets.inventory.pet_details.stats.pwr",
            { it.flatPower },
            { it.power }
        )
    }

    private class ModifierStatItem(
        private val statType: ModifierStatType,
        private val context: PetDetailsUI
    ) : UIItem() {
        override suspend fun render(previous: ItemStack?): ItemStack {
            val player = viewer.get()
            val stats = context.resolveStats(player)
            val lore = mutableListOf<Component>()

            if (stats != null && stats.currentLevel != null) {
                val currentLevel = stats.currentLevel
                val nextLevel = stats.nextLevel
                val hasNext = nextLevel != null && nextLevel != currentLevel

                val flatCurrent = statType.flatExtractor(currentLevel)
                val effective = statType.effectiveExtractor(stats)

                lore.add(i18n("${statType.keyPrefix}.value", formatModifierPercent(flatCurrent)))
                if (abs(effective - flatCurrent) > 1e-6) {
                    lore.add(i18n("${statType.keyPrefix}.buffed", formatModifierPercent(effective)))
                }
                if (hasNext) {
                    val flatNext = statType.flatExtractor(nextLevel)
                    lore.add(
                        i18n(
                            "${statType.keyPrefix}.next",
                            formatModifierPercent(flatCurrent),
                            formatModifierPercent(flatNext)
                        )
                    )
                } else {
                    lore.add(i18n("mcpets.inventory.pet_details.stats.max_level"))
                }
            } else {
                lore.add(i18n("${statType.keyPrefix}.value", formatModifierPercent(1.0)))
                lore.add(i18n("mcpets.inventory.pet_details.stats.no_levels"))
            }

            return buildIcon(
                statType.material,
                i18n("${statType.keyPrefix}.title"),
                lore
            )
        }
    }

    // --- Row 4, Cols 1-4: Utility Info ---

    private class CooldownInfoItem(private val context: PetDetailsUI) : UIItem() {
        override suspend fun render(previous: ItemStack?): ItemStack {
            val player = viewer.get()
            val stats = context.resolveStats(player)
            val lore = mutableListOf<Component>()

            if (stats != null && stats.currentLevel != null) {
                val currentLevel = stats.currentLevel
                val nextLevel = stats.nextLevel
                val hasNext = nextLevel != null && nextLevel != currentLevel

                if (hasNext && nextLevel.respawnCooldown != currentLevel.respawnCooldown) {
                    lore.add(
                        i18n(
                            "mcpets.inventory.pet_details.info.cooldown.respawn_next",
                            formatSeconds(currentLevel.respawnCooldown),
                            formatSeconds(nextLevel.respawnCooldown)
                        )
                    )
                } else {
                    lore.add(
                        i18n(
                            "mcpets.inventory.pet_details.info.cooldown.respawn",
                            formatSeconds(currentLevel.respawnCooldown)
                        )
                    )
                }

                if (stats.isRespawnTimerRunning) {
                    lore.add(
                        i18n(
                            "mcpets.inventory.pet_details.info.cooldown.respawn_active",
                            formatSeconds(stats.respawnTimer.remainingTime)
                        )
                    )
                }

                if (hasNext && nextLevel.revokeCooldown != currentLevel.revokeCooldown) {
                    lore.add(
                        i18n(
                            "mcpets.inventory.pet_details.info.cooldown.revoke_next",
                            formatSeconds(currentLevel.revokeCooldown),
                            formatSeconds(nextLevel.revokeCooldown)
                        )
                    )
                } else {
                    lore.add(
                        i18n(
                            "mcpets.inventory.pet_details.info.cooldown.revoke",
                            formatSeconds(currentLevel.revokeCooldown)
                        )
                    )
                }

                if (stats.isRevokeTimerRunning) {
                    lore.add(
                        i18n(
                            "mcpets.inventory.pet_details.info.cooldown.revoke_active",
                            formatSeconds(stats.revokeTimer.remainingTime)
                        )
                    )
                }
            } else {
                val defaultRespawn = GlobalConfig.getInstance().defaultRespawnCooldown
                lore.add(
                    i18n(
                        "mcpets.inventory.pet_details.info.cooldown.respawn",
                        formatSeconds(defaultRespawn)
                    )
                )
                lore.add(i18n("mcpets.inventory.pet_details.stats.no_levels"))
            }

            return buildIcon(
                Material.CLOCK,
                i18n("mcpets.inventory.pet_details.info.cooldown.title"),
                lore
            )
        }
    }

    private class InventoryInfoItem(private val context: PetDetailsUI) : UIItem() {
        override suspend fun render(previous: ItemStack?): ItemStack {
            val player = viewer.get()
            val active = context.activeInstance(player)
            val stats = context.resolveStats(player)
            val currentSize = context.effectiveInventorySize(active, stats)
            val lore = mutableListOf<Component>()

            val nextLevel = stats?.nextLevel
            val hasNext = stats?.currentLevel != null && nextLevel != null && nextLevel != stats.currentLevel
            val nextSize = if (hasNext) context.inventorySizeForLevel(nextLevel) else currentSize

            if (currentSize <= 0 && nextSize <= 0) {
                lore.add(i18n("mcpets.inventory.pet_details.info.inventory.none"))
            } else if (hasNext && nextSize != currentSize) {
                lore.add(
                    i18n(
                        "mcpets.inventory.pet_details.info.inventory.slots_next",
                        currentSize,
                        nextSize
                    )
                )
            } else {
                lore.add(i18n("mcpets.inventory.pet_details.info.inventory.slots", currentSize))
            }

            return buildIcon(
                Material.CHEST,
                i18n("mcpets.inventory.pet_details.info.inventory.title"),
                lore
            )
        }
    }

    private class RideInfoItem(private val context: PetDetailsUI) : UIItem() {
        override suspend fun render(previous: ItemStack?): ItemStack {
            val player = viewer.get()
            val pet = context.pet
            val mountable = pet.isMountable && GlobalConfig.getInstance().isMountable
            val lore = mutableListOf<Component>()

            lore.add(
                i18n(
                    "mcpets.inventory.pet_details.info.ride.mountable",
                    if (mountable) {
                        i18n("mcpets.inventory.pet_details.common.yes")
                    } else {
                        i18n("mcpets.inventory.pet_details.common.no")
                    }
                )
            )

            if (mountable) {
                val mountType = pet.mountType?.takeIf { it.isNotBlank() }
                if (mountType != null) {
                    lore.add(i18n("mcpets.inventory.pet_details.info.ride.type", mountType))
                }

                val mountPerm = pet.mountPermission?.takeIf { it.isNotBlank() }
                if (mountPerm != null) {
                    val permState = if (player.hasPermission(mountPerm)) {
                        i18n("mcpets.inventory.pet_details.info.ride.permission_granted")
                    } else {
                        i18n("mcpets.inventory.pet_details.info.ride.permission_missing")
                    }
                    lore.add(i18n("mcpets.inventory.pet_details.info.ride.permission", permState))
                }
            }

            return buildIcon(
                Material.SADDLE,
                i18n("mcpets.inventory.pet_details.info.ride.title"),
                lore
            )
        }
    }

    private class PetModeToggleItem(private val context: PetDetailsUI) : UIItem() {
        override suspend fun render(previous: ItemStack?): ItemStack {
            val player = viewer.get()
            val mode = context.resolveMode(player)
            val display = when (mode) {
                PetCombatMode.ACTIVE -> ModeDisplay(
                    material = Material.IRON_SWORD,
                    titleKey = "mcpets.inventory.pet_details.mode.title_active",
                    descriptionKey = "mcpets.inventory.pet_details.mode.description_active",
                    actionKey = "mcpets.inventory.pet_details.mode.click_to_passive"
                )
                PetCombatMode.PASSIVE -> ModeDisplay(
                    material = Material.FEATHER,
                    titleKey = "mcpets.inventory.pet_details.mode.title_passive",
                    descriptionKey = "mcpets.inventory.pet_details.mode.description_passive",
                    actionKey = "mcpets.inventory.pet_details.mode.click_to_active"
                )
            }

            return buildIcon(
                display.material,
                i18n(display.titleKey),
                listOf(
                    i18n(display.descriptionKey),
                    Component.empty(),
                    i18n(display.actionKey)
                )
            )
        }

        override suspend fun onInteract(event: UIClickEvent) {
            context.toggleMode(event.whoClicked)
        }

        override fun getInteractSound(): String = CLICK_SOUND

        private data class ModeDisplay(
            val material: Material,
            val titleKey: String,
            val descriptionKey: String,
            val actionKey: String
        )
    }

    // --- Row 3 & Row 4, Cols 6-9: Battle Profile Placeholders ---

    private class BattleSlotItem(
        private val slot: PetBattleSlot,
        private val context: PetDetailsUI
    ) : UIItem() {
        override suspend fun render(previous: ItemStack?): ItemStack {
            val player = viewer.get()
            val provided = context.battleDisplay(player, slot)
            if (provided != null) {
                return if (provided.locked) {
                    buildLockedIcon(provided.title, provided.lore)
                } else {
                    buildIcon(provided.material, provided.title, provided.lore)
                }
            }

            val (material, titleKey, locked) = when (slot) {
                PetBattleSlot.TYPE -> Triple(Material.BLAZE_POWDER, "mcpets.inventory.pet_details.battle.type.title", false)
                PetBattleSlot.BATTLE_LEVEL -> Triple(Material.EXPERIENCE_BOTTLE, "mcpets.inventory.pet_details.battle.level.title", false)
                PetBattleSlot.RANK -> Triple(Material.GOLD_INGOT, "mcpets.inventory.pet_details.battle.rank.title", false)
                PetBattleSlot.TEAM -> Triple(Material.RED_BANNER, "mcpets.inventory.pet_details.battle.team.title", false)
                PetBattleSlot.ABILITY_1 -> Triple(Material.ENCHANTED_BOOK, "mcpets.inventory.pet_details.battle.ability_1.title", false)
                PetBattleSlot.ABILITY_2 -> Triple(Material.BOOK, "mcpets.inventory.pet_details.battle.ability_2.title", false)
                PetBattleSlot.ABILITY_3 -> Triple(Material.RED_STAINED_GLASS_PANE, "mcpets.inventory.pet_details.battle.ability_3.title", true)
                PetBattleSlot.ROLE -> Triple(Material.COMPASS, "mcpets.inventory.pet_details.battle.role.title", false)
            }

            val lore = buildList {
                if (locked) {
                    add(i18n("mcpets.inventory.pet_details.battle.ability_locked"))
                }
                add(i18n("mcpets.inventory.pet_details.battle.coming_soon"))
            }
            return if (locked) {
                buildLockedIcon(i18n(titleKey), lore)
            } else {
                buildIcon(material, i18n(titleKey), lore)
            }
        }
    }

    // --- Row 6: Action Buttons ---

    private class SkinsButtonItem(private val context: PetDetailsUI) : UIItem() {
        override suspend fun render(previous: ItemStack?): ItemStack? {
            if (!context.pet.hasSkins()) return null
            return buildIcon(
                Material.LEATHER_CHESTPLATE,
                i18n("mcpets.inventory.pet_details.skins.title"),
                listOf(i18n("mcpets.inventory.pet_details.skins.lore"))
            )
        }

        override suspend fun onInteract(event: UIClickEvent) {
            if (!context.pet.hasSkins()) return
            val player = event.whoClicked
            bukkitThread<Unit> {
                PetSkin.openInventory(player, context.activeInstance(player) ?: context.pet)
            }
        }

        override fun getInteractSound(): String? = if (context.pet.hasSkins()) CLICK_SOUND else null
    }

    private class RenameButtonItem(private val context: PetDetailsUI) : UIItem() {
        override suspend fun render(previous: ItemStack?): ItemStack? {
            if (!GlobalConfig.getInstance().isNameable) return null
            val player = viewer.get()
            val active = context.activeInstance(player)
            val nickname = context.resolveNickname(player, active)
            val lore = mutableListOf<Component>()
            if (nickname != null) {
                lore.add(i18n("mcpets.inventory.pet_details.rename.current", nickname))
            }
            if (active != null) {
                lore.add(i18n("mcpets.inventory.pet_details.rename.lore"))
            } else {
                lore.add(i18n("mcpets.inventory.pet_details.rename.requires_active"))
            }
            return buildIcon(
                Material.NAME_TAG,
                i18n("mcpets.inventory.pet_details.rename.title"),
                lore
            )
        }

        override suspend fun onInteract(event: UIClickEvent) {
            if (!GlobalConfig.getInstance().isNameable) return
            val player = event.whoClicked
            bukkitThread<Unit> {
                val active = context.activeInstance(player)
                if (active != null && active.isStillHere()) {
                    active.setLastInteractedWith(player)
                    player.closeInventory()
                    PetInteractionMenuListener.changeName(player)
                }
            }
        }

        override fun getInteractSound(): String? = if (GlobalConfig.getInstance().isNameable) CLICK_SOUND else null
    }

    private class SummonRecallButtonItem(private val context: PetDetailsUI) : UIItem() {
        override suspend fun render(previous: ItemStack?): ItemStack {
            val player = viewer.get()
            val active = context.activeInstance(player)
            val stats = context.resolveStats(player)

            if (active != null) {
                return buildIcon(
                    Material.RED_DYE,
                    i18n("mcpets.inventory.pet_details.summon.recall_title"),
                    listOf(i18n("mcpets.inventory.pet_details.summon.recall_lore"))
                )
            }

            val cooldownSeconds = when {
                stats != null && stats.isRespawnTimerRunning -> stats.respawnTimer.remainingTime
                stats != null && stats.isRevokeTimerRunning -> stats.revokeTimer.remainingTime
                else -> 0
            }

            val lore = buildList {
                if (cooldownSeconds > 0) {
                    add(i18n("mcpets.inventory.pet_details.summon.cooldown", formatSeconds(cooldownSeconds)))
                }
                add(i18n("mcpets.inventory.pet_details.summon.summon_lore"))
            }
            return buildIcon(
                if (cooldownSeconds > 0) Material.GRAY_DYE else Material.LIME_DYE,
                i18n("mcpets.inventory.pet_details.summon.summon_title"),
                lore
            )
        }

        override suspend fun onInteract(event: UIClickEvent) {
            context.toggleSummon(event.whoClicked)
        }

        override fun getInteractSound(): String = CLICK_SOUND
    }

    private class PetBagButtonItem(private val context: PetDetailsUI) : UIItem() {
        override suspend fun render(previous: ItemStack?): ItemStack {
            val player = viewer.get()
            val active = context.activeInstance(player)
            val stats = context.resolveStats(player)
            val invSize = context.effectiveInventorySize(active, stats)

            if (active != null && active.isStillHere() && invSize > 0) {
                return buildIcon(
                    Material.CHEST,
                    i18n("mcpets.inventory.pet_details.bag.title"),
                    listOf(
                        i18n("mcpets.inventory.pet_details.bag.lore", invSize),
                        i18n("mcpets.inventory.pet_details.bag.click")
                    )
                )
            }

            val reason = if (invSize <= 0) {
                i18n("mcpets.inventory.pet_details.bag.disabled.no_inventory")
            } else {
                i18n("mcpets.inventory.pet_details.bag.disabled.not_active")
            }
            return buildIcon(
                Material.GRAY_DYE,
                i18n("mcpets.inventory.pet_details.bag.disabled.title"),
                listOf(reason)
            )
        }

        override suspend fun onInteract(event: UIClickEvent) {
            val player = event.whoClicked
            bukkitThread<Unit> {
                val active = context.activeInstance(player)
                if (active != null && active.isStillHere() && active.inventorySize > 0) {
                    player.closeInventory()
                    PetInteractionMenuListener.inventory(player, active)
                }
            }
        }

        override fun getInteractSound(): String = CLICK_SOUND
    }

    private class CloseButtonItem : UIItem() {
        override suspend fun render(previous: ItemStack?): ItemStack {
            return buildIcon(
                Material.BARRIER,
                i18n("mcpets.inventory.pet_details.close.title"),
                listOf(i18n("mcpets.inventory.pet_details.close.lore"))
            )
        }

        override suspend fun onInteract(event: UIClickEvent) {
            val player = event.whoClicked
            bukkitThread<Unit> {
                player.closeInventory()
            }
        }

        override fun getInteractSound(): String = CLICK_SOUND
    }

    companion object {
        private const val XP_SEGMENTS = 7
        private const val XP_SEGMENT_STEPS = 4
        private const val XP_ITEM_MODEL_NAMESPACE = "griefergames"
        private const val CLICK_SOUND = "griefergames:gui.click_general"

        internal fun calculateXpProgress(
            experience: Double,
            currentThreshold: Double,
            nextThreshold: Double
        ): Double {
            val needed = nextThreshold - currentThreshold
            if (needed <= 0.0) return 1.0
            return ((experience - currentThreshold) / needed).coerceIn(0.0, 1.0)
        }

        internal fun calculateXpSegmentFill(segmentIndex: Int, progress: Double): Int {
            val clampedProgress = progress.coerceIn(0.0, 1.0)
            val quarters = floor(clampedProgress * XP_SEGMENTS * XP_SEGMENT_STEPS).toInt()
                .coerceIn(0, XP_SEGMENTS * XP_SEGMENT_STEPS)
            return (quarters - segmentIndex * XP_SEGMENT_STEPS).coerceIn(0, XP_SEGMENT_STEPS) * 25
        }

        internal fun xpSegmentModelKey(segmentIndex: Int, fillPercent: Int): String {
            val position = when (segmentIndex) {
                0 -> "left"
                XP_SEGMENTS - 1 -> "right"
                else -> "mid"
            }
            return "custom/gui/mcpets/xp/${position}_${fillPercent}"
        }

        private fun buildXpSegmentIcon(
            segmentIndex: Int,
            fillPercent: Int,
            title: Component,
            lore: List<Component>
        ): ItemStack {
            return ItemStack(Material.PAPER).apply {
                editMeta { meta ->
                    meta.displayName(title)
                    meta.lore(lore)
                }
                setData(
                    DataComponentTypes.ITEM_MODEL,
                    Key.key(XP_ITEM_MODEL_NAMESPACE, xpSegmentModelKey(segmentIndex, fillPercent))
                )
            }
        }

        private fun buildLockedIcon(
            title: Component,
            lore: List<Component>
        ): ItemStack {
            return buildIcon(Material.RED_STAINED_GLASS_PANE, title, lore).apply {
                setCustomModelData("gui", "locked_slot")
            }
        }

        private fun buildIcon(
            material: Material,
            title: Component,
            lore: List<Component>
        ): ItemStack {
            return ItemStack(material).apply {
                editMeta { meta ->
                    meta.displayName(title)
                    meta.lore(lore)
                    meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES)
                }
            }
        }

        private fun roundUpInventorySize(raw: Int): Int {
            val rounded = ((raw + 8) / 9) * 9
            return minOf(54, rounded)
        }

        private fun formatModifierPercent(value: Double): String {
            val delta = value - 1.0
            val percent = (100.0 * delta).toInt()
            return if (delta < 0.0) "$percent%" else "+$percent%"
        }

        private fun formatNumber(value: Double): String {
            return value.toInt().toString()
        }

        private fun formatDecimal(value: Double): String {
            return if (value % 1.0 == 0.0) {
                value.toInt().toString()
            } else {
                String.format(java.util.Locale.US, "%.1f", value)
            }
        }

        private fun formatSeconds(seconds: Int): String {
            val clamped = seconds.coerceAtLeast(0)
            val minutes = clamped / 60
            val rem = clamped % 60
            return if (minutes > 0) "${minutes}m ${rem}s" else "${rem}s"
        }
    }
}
