package net.griefergames.mcpets.ui

import fr.nocsy.mcpets.data.Pet
import fr.nocsy.mcpets.data.PetSkin
import fr.nocsy.mcpets.data.config.GlobalConfig
import fr.nocsy.mcpets.data.config.Language
import fr.nocsy.mcpets.data.livingpets.PetStats
import fr.nocsy.mcpets.listeners.PetInteractionMenuListener
import io.papermc.paper.datacomponent.DataComponentTypes
import net.griefergames.mcpets.active.PetAccess
import net.griefergames.mcpets.descriptionLore
import net.griefergames.mcpets.displayName
import net.griefergames.mcpets.mode.PetCombatMode
import net.griefergames.mcpets.petModeService
import net.griefergames.singularity.ui.bukkitThread
import net.griefergames.singularity.ui.framework.UIClickEvent
import net.griefergames.singularity.ui.framework.component.UIItem
import net.griefergames.singularity.ui.library.standard.InventoryUI
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.i18n
import org.bukkit.Material
import org.bukkit.Sound
import org.bukkit.SoundCategory
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.ItemStack

class PetInteractionUI(
    val pet: Pet,
) : InventoryUI(
    title = i18n("mcpets.inventory.pet_interact.title", pet.displayName()),
    rowCount = 4,
    hasSpacers = false,
    hasBackButton = false,
) {

    init {
        // Row 2: Skins (10), Rename (11), Pet info (13), Ride (15), Mode toggle (16)
        register(2, 2, SkinsButtonItem(this))
        register(3, 2, RenameButtonItem(this))
        register(5, 2, PetInfoItem(this))
        register(7, 2, RideButtonItem(this))
        register(8, 2, ModeToggleButtonItem(this))

        // Row 3: Pet bag (20), Recall (22), Details (24)
        register(3, 3, PetBagButtonItem(this))
        register(5, 3, RecallButtonItem(this))
        register(7, 3, DetailsButtonItem(this))

        // Row 4: Back to Pets menu (27), Close (35)
        register(1, 4, BackButtonItem())
        register(9, 4, CloseButtonItem())
    }

    internal fun activePet(player: Player): Pet? {
        if (pet.isStillHere() && PetAccess.owner(pet) == player.uniqueId) {
            return pet
        }
        return pet.activeInstanceFor(player)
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

    internal suspend fun reopen(player: Player) {
        val active = activePet(player) ?: return
        PetInteractionUI(active).withPrevious(previousUI).open(player)
    }

    // --- Slot 10 (2,2): Skins ---

    private class SkinsButtonItem(private val context: PetInteractionUI) : UIItem() {
        override suspend fun render(previous: ItemStack?): ItemStack {
            return if (context.pet.hasSkins()) {
                buildModelButton(
                    modelPath = "$MCPETS_BUTTON_PREFIX/skins",
                    title = i18n("mcpets.inventory.pet_details.skins.title"),
                    lore = listOf(i18n("mcpets.inventory.pet_details.skins.lore")),
                )
            } else {
                buildModelButton(
                    modelPath = "$MCPETS_BUTTON_PREFIX/skins_off",
                    title = i18n("mcpets.inventory.pet_interact.skins.unavailable_title"),
                    lore = listOf(i18n("mcpets.inventory.pet_interact.skins.unavailable")),
                )
            }
        }

        override suspend fun onInteract(event: UIClickEvent) {
            val player = event.whoClicked
            if (!context.pet.hasSkins()) {
                playDenySound(player)
                return
            }
            playInteractionSound(player, CLICK_SOUND)
            bukkitThread<Unit> {
                PetSkin.openInventory(player, context.activePet(player) ?: context.pet)
            }
        }
    }

    // --- Slot 11 (3,2): Rename ---

    private class RenameButtonItem(private val context: PetInteractionUI) : UIItem() {
        override suspend fun render(previous: ItemStack?): ItemStack {
            val player = viewer.get()
            val active = context.activePet(player)
            val nickname = context.pet.resolveNicknameFor(player, active)
            val lore = buildList {
                if (nickname != null) {
                    add(i18n("mcpets.inventory.pet_details.rename.current", nickname))
                }
                add(i18n("mcpets.inventory.pet_details.rename.lore"))
            }
            return buildModelButton(
                modelPath = "$MCPETS_BUTTON_PREFIX/rename",
                title = i18n("mcpets.inventory.pet_details.rename.title"),
                lore = lore,
            )
        }

        override suspend fun onInteract(event: UIClickEvent) {
            val player = event.whoClicked
            PetRenameDialog.open(player, context.pet) {
                context.reopen(player)
            }
        }

        override fun getInteractSound(): String = CLICK_SOUND
    }

    // --- Slot 13 (5,2): Pet Info Centrepiece ---

    private class PetInfoItem(private val context: PetInteractionUI) : UIItem() {
        override suspend fun render(previous: ItemStack?): ItemStack {
            val player = viewer.get()
            val active = context.activePet(player)
            val stats = context.pet.resolveStatsFor(player, active)
            val nickname = context.pet.resolveNicknameFor(player, active)

            val petItemStack = context.pet.buildItem(context.pet.icon?.clone(), false)
            petItemStack.editMeta { meta ->
                val title = if (nickname != null) {
                    i18n(
                        "mcpets.inventory.pets.item.name_with_nickname",
                        context.pet.displayName(true),
                        nickname,
                    )
                } else {
                    context.pet.displayName(true)
                }
                meta.displayName(title)

                val lore = mutableListOf<Component>()
                lore.addAll(context.pet.descriptionLore(meta.lore()))
                lore.add(statusComponent(player, active, stats))

                val currentLevel = stats?.currentLevel
                if (stats != null && currentLevel != null) {
                    lore.add(i18n("mcpets.inventory.pets.item.level", currentLevel.levelName))

                    val currentHealth = resolveCurrentHealth(active, stats)
                    lore.add(
                        i18n(
                            "mcpets.inventory.pets.item.hp",
                            formatWholeNumber(currentHealth),
                            formatWholeNumber(currentLevel.maxHealth),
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
                                formatWholeNumber(nextLevel.expThreshold),
                            )
                        )
                    }
                }

                meta.lore(lore)
                meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ADDITIONAL_TOOLTIP)
            }
            return petItemStack
        }

        private fun statusComponent(player: Player, active: Pet?, stats: PetStats?): Component {
            return when {
                active != null -> i18n("mcpets.inventory.pets.item.status.active")
                stats != null && stats.isRespawnTimerRunning -> i18n(
                    "mcpets.inventory.pets.item.status.respawn_cooldown",
                    formatCooldownSeconds(stats.respawnTimer.remainingTime),
                )
                stats != null && stats.isRevokeTimerRunning -> i18n(
                    "mcpets.inventory.pets.item.status.revoke_cooldown",
                    formatCooldownSeconds(stats.revokeTimer.remainingTime),
                )
                context.pet.isCheckPermission && context.pet.permission != null && !player.hasPermission(context.pet.permission) ->
                    i18n("mcpets.inventory.pets.item.status.locked")
                else -> i18n("mcpets.inventory.pets.item.status.available")
            }
        }
    }

    // --- Slot 15 (7,2): Ride ---

    private class RideButtonItem(private val context: PetInteractionUI) : UIItem() {
        private fun isMountable(): Boolean =
            GlobalConfig.getInstance().isMountable && context.pet.isMountable

        override suspend fun render(previous: ItemStack?): ItemStack {
            return if (isMountable()) {
                buildModelButton(
                    modelPath = "$MCPETS_BUTTON_PREFIX/ride",
                    title = i18n("mcpets.inventory.pet_interact.ride.title"),
                    lore = listOf(i18n("mcpets.inventory.pet_interact.ride.lore")),
                )
            } else {
                buildModelButton(
                    modelPath = "$MCPETS_BUTTON_PREFIX/ride_off",
                    title = i18n("mcpets.inventory.pet_interact.ride.unavailable_title"),
                    lore = listOf(i18n("mcpets.inventory.pet_interact.ride.unavailable")),
                )
            }
        }

        override suspend fun onInteract(event: UIClickEvent) {
            val player = event.whoClicked
            if (!isMountable()) {
                playDenySound(player)
                return
            }
            playInteractionSound(player, CLICK_SOUND)
            bukkitThread<Unit> {
                val active = context.activePet(player)
                player.closeInventory()
                if (active != null && active.isStillHere()) {
                    PetInteractionMenuListener.mount(player, active)
                } else {
                    Language.REVOKED_BEFORE_CHANGES.sendMessage(player)
                }
            }
        }
    }

    // --- Slot 16 (8,2): Mode Toggle ---

    private class ModeToggleButtonItem(private val context: PetInteractionUI) : UIItem() {
        override suspend fun render(previous: ItemStack?): ItemStack {
            val player = viewer.get()
            return when (context.resolveMode(player)) {
                PetCombatMode.ACTIVE -> buildModelButton(
                    modelPath = "$MCPETS_BUTTON_PREFIX/mode_active",
                    title = i18n("mcpets.inventory.pet_details.mode.title_active"),
                    lore = listOf(
                        i18n("mcpets.inventory.pet_details.mode.description_active"),
                        Component.empty(),
                        i18n("mcpets.inventory.pet_details.mode.click_to_passive"),
                    ),
                )
                PetCombatMode.PASSIVE -> buildModelButton(
                    modelPath = "$MCPETS_BUTTON_PREFIX/mode_passive",
                    title = i18n("mcpets.inventory.pet_details.mode.title_passive"),
                    lore = listOf(
                        i18n("mcpets.inventory.pet_details.mode.description_passive"),
                        Component.empty(),
                        i18n("mcpets.inventory.pet_details.mode.click_to_active"),
                    ),
                )
            }
        }

        override suspend fun onInteract(event: UIClickEvent) {
            context.toggleMode(event.whoClicked)
        }

        override fun getInteractSound(): String = CLICK_SOUND
    }

    // --- Slot 20 (3,3): Pet Bag ---

    private class PetBagButtonItem(private val context: PetInteractionUI) : UIItem() {
        private fun resolvedInventorySize(player: Player): Int {
            val active = context.activePet(player)
            return active?.inventorySize ?: context.pet.inventorySize
        }

        override suspend fun render(previous: ItemStack?): ItemStack {
            val player = viewer.get()
            val invSize = resolvedInventorySize(player)
            return if (invSize > 0) {
                buildModelButton(
                    modelPath = "$MCPETS_BUTTON_PREFIX/pet_inventory",
                    title = i18n("mcpets.inventory.pet_details.bag.title"),
                    lore = listOf(
                        i18n("mcpets.inventory.pet_details.bag.lore", invSize),
                        i18n("mcpets.inventory.pet_details.bag.click"),
                    ),
                )
            } else {
                buildModelButton(
                    modelPath = "$MCPETS_BUTTON_PREFIX/pet_inventory_off",
                    title = i18n("mcpets.inventory.pet_interact.bag.unavailable_title"),
                    lore = listOf(i18n("mcpets.inventory.pet_interact.bag.unavailable")),
                )
            }
        }

        override suspend fun onInteract(event: UIClickEvent) {
            val player = event.whoClicked
            if (resolvedInventorySize(player) <= 0) {
                playDenySound(player)
                return
            }
            playInteractionSound(player, CLICK_SOUND)
            bukkitThread<Unit> {
                val active = context.activePet(player)
                player.closeInventory()
                if (active != null && active.isStillHere() && active.inventorySize > 0) {
                    PetInteractionMenuListener.inventory(player, active)
                } else {
                    Language.REVOKED_BEFORE_CHANGES.sendMessage(player)
                }
            }
        }
    }

    // --- Slot 22 (5,3): Recall / Pack Up ---

    private class RecallButtonItem(private val context: PetInteractionUI) : UIItem() {
        override suspend fun render(previous: ItemStack?): ItemStack {
            return buildModelButton(
                modelPath = "$MCPETS_BUTTON_PREFIX/recall",
                title = i18n("mcpets.inventory.pet_details.summon.recall_title"),
                lore = listOf(i18n("mcpets.inventory.pet_details.summon.recall_lore")),
            )
        }

        override suspend fun onInteract(event: UIClickEvent) {
            val player = event.whoClicked
            bukkitThread<Unit> {
                val active = context.activePet(player)
                player.closeInventory()
                if (active != null && active.isStillHere()) {
                    PetInteractionMenuListener.revoke(player, active)
                } else {
                    Language.REVOKED_BEFORE_CHANGES.sendMessage(player)
                }
            }
        }

        override fun getInteractSound(): String = CLICK_SOUND
    }

    // --- Slot 24 (7,3): Open Details ---

    private class DetailsButtonItem(private val context: PetInteractionUI) : UIItem() {
        override suspend fun render(previous: ItemStack?): ItemStack {
            return buildModelButton(
                modelPath = "$MCPETS_BUTTON_PREFIX/details",
                title = i18n("mcpets.inventory.pet_interact.details.title"),
                lore = listOf(i18n("mcpets.inventory.pet_interact.details.lore")),
            )
        }

        override suspend fun onInteract(event: UIClickEvent) {
            PetDetailsUI(context.pet).withPrevious(context).open(event.whoClicked)
        }

        override fun getInteractSound(): String = CLICK_SOUND
    }

    // --- Slot 27 (1,4): Back to Pets Menu ---

    private class BackButtonItem : UIItem() {
        override suspend fun render(previous: ItemStack?): ItemStack {
            return buildModelButton(
                modelPath = BACK_BUTTON_MODEL,
                title = i18n("mcpets.inventory.pet_interact.back.title"),
                lore = listOf(i18n("mcpets.inventory.pet_interact.back.lore")),
            )
        }

        override suspend fun onInteract(event: UIClickEvent) {
            val player = event.whoClicked
            PetsMenu(player).open(player)
        }

        override fun getInteractSound(): String = CLICK_SOUND
    }

    // --- Slot 35 (9,4): Close ---

    private class CloseButtonItem : UIItem() {
        override suspend fun render(previous: ItemStack?): ItemStack {
            return buildModelButton(
                modelPath = "$MCPETS_BUTTON_PREFIX/close",
                title = i18n("mcpets.inventory.pet_details.close.title"),
                lore = listOf(i18n("mcpets.inventory.pet_details.close.lore")),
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
        private const val ITEM_MODEL_NAMESPACE = "griefergames"
        private const val MCPETS_BUTTON_PREFIX = "custom/gui/mcpets/buttons"
        private const val BACK_BUTTON_MODEL = "custom/gui/buttons/back"
        private const val CLICK_SOUND = "griefergames:gui.click_general"

        private fun buildModelButton(
            modelPath: String,
            title: Component,
            lore: List<Component>,
        ): ItemStack {
            return ItemStack(Material.PAPER).apply {
                editMeta { meta ->
                    meta.displayName(title)
                    meta.lore(lore)
                    meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES)
                }
                setData(
                    DataComponentTypes.ITEM_MODEL,
                    Key.key(ITEM_MODEL_NAMESPACE, modelPath),
                )
            }
        }

        private suspend fun playDenySound(player: Player) {
            bukkitThread<Unit> {
                player.playSound(
                    player.location,
                    Sound.BLOCK_NOTE_BLOCK_BASS,
                    SoundCategory.MASTER,
                    0.5f,
                    0.8f,
                )
            }
        }
    }
}
