package net.griefergames.mcpets.ui

import fr.nocsy.mcpets.MCPets
import fr.nocsy.mcpets.PPermission
import fr.nocsy.mcpets.data.Pet
import fr.nocsy.mcpets.data.config.GlobalConfig
import fr.nocsy.mcpets.data.config.Language
import fr.nocsy.mcpets.data.sql.Databases
import fr.nocsy.mcpets.data.sql.PlayerData
import fr.nocsy.mcpets.utils.Utils
import io.papermc.paper.dialog.Dialog
import io.papermc.paper.dialog.DialogResponseView
import io.papermc.paper.registry.data.dialog.ActionButton
import io.papermc.paper.registry.data.dialog.DialogBase
import io.papermc.paper.registry.data.dialog.action.DialogAction
import io.papermc.paper.registry.data.dialog.body.DialogBody
import io.papermc.paper.registry.data.dialog.input.DialogInput
import io.papermc.paper.registry.data.dialog.type.DialogType
import kotlinx.coroutines.launch
import net.griefergames.mcpets.displayName
import net.griefergames.mcpets.mcPetsScope
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickCallback
import net.kyori.adventure.text.i18n
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import net.kyori.adventure.translation.GlobalTranslator
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.plugin.java.JavaPlugin
import java.util.UUID
import java.util.logging.Level

/**
 * Paper Dialog for renaming a pet (active or inactive).
 *
 * Dialog packets skip singularity-i18n's packet rewriter, so all [i18n] components
 * rendered inside the dialog must be resolved via [GlobalTranslator] before [Player.showDialog].
 */
object PetRenameDialog {

    private const val INPUT_KEY = "pet_name"
    private const val INPUT_WIDTH = 300
    private const val BUTTON_WIDTH = 150
    private const val COLOR_CODE_ALLOWANCE = 64
    private const val MAX_COLORED_INPUT_LENGTH = 256

    fun open(
        player: Player,
        pet: Pet,
        onDone: (suspend () -> Unit)? = null
    ) {
        runOnMain {
            if (!GlobalConfig.getInstance().isNameable) {
                MCPets.getLog().info("[MCPets] Rename dialog aborted for ${player.name} (pet=${pet.id}): GlobalConfig.isNameable is false")
                player.sendMessage(i18n("mcpets.dialog.rename.error.disabled"))
                return@runOnMain
            }

            if (!canRenamePet(player, pet)) {
                MCPets.getLog().info("[MCPets] Rename dialog aborted for ${player.name} (pet=${pet.id}): missing pet permission (${pet.permission})")
                player.sendMessage(i18n("mcpets.dialog.rename.error.no_permission"))
                return@runOnMain
            }

            val active = pet.activeInstanceFor(player)

            val maxNameLength = GlobalConfig.getInstance().maxNameLength.coerceAtLeast(1)
            val hasColorPermission = player.hasPermission(PPermission.COLOR.permission)
            val inputMaxLength = if (hasColorPermission) {
                maxOf(maxNameLength, (maxNameLength + COLOR_CODE_ALLOWANCE).coerceAtMost(MAX_COLORED_INPUT_LENGTH))
            } else {
                maxNameLength
            }

            val initialName = resolveInitialName(player, pet, active, hasColorPermission, inputMaxLength)

            val dialog = try {
                buildDialog(player, pet, initialName, maxNameLength, inputMaxLength, onDone)
            } catch (t: Throwable) {
                MCPets.getLog().log(Level.SEVERE, "[MCPets] Failed to build rename dialog for ${player.name} (pet=${pet.id})", t)
                return@runOnMain
            }

            // Close the inventory first and open the dialog on the next tick so the client's
            // container-close packet does not race with or dismiss the incoming dialog screen.
            player.closeInventory()
            Bukkit.getScheduler().runTaskLater(JavaPlugin.getPlugin(MCPets::class.java), Runnable {
                if (!player.isOnline) {
                    MCPets.getLog().info("[MCPets] Rename dialog aborted for ${player.name} (pet=${pet.id}): player went offline before dialog open")
                    return@Runnable
                }
                try {
                    player.showDialog(dialog)
                } catch (t: Throwable) {
                    MCPets.getLog().log(Level.SEVERE, "[MCPets] Failed to show rename dialog for ${player.name} (pet=${pet.id})", t)
                }
            }, 1L)
        }
    }

    private fun buildDialog(
        player: Player,
        pet: Pet,
        initialName: String,
        maxNameLength: Int,
        inputMaxLength: Int,
        onDone: (suspend () -> Unit)?
    ): Dialog {
        val confirmButton = ActionButton.create(
            player.resolve(i18n("mcpets.dialog.rename.button.confirm")),
            player.resolve(i18n("mcpets.dialog.rename.button.confirm_tooltip")),
            BUTTON_WIDTH,
            DialogAction.customClick(
                { view, audience -> handleConfirm(view, audience, pet, onDone) },
                ClickCallback.Options.builder().uses(1).build()
            )
        )

        val resetButton = ActionButton.create(
            player.resolve(i18n("mcpets.dialog.rename.button.reset")),
            player.resolve(i18n("mcpets.dialog.rename.button.reset_tooltip")),
            BUTTON_WIDTH,
            DialogAction.customClick(
                { _, audience -> handleReset(audience, pet, onDone) },
                ClickCallback.Options.builder().uses(1).build()
            )
        )

        val cancelButton = ActionButton.create(
            player.resolve(i18n("mcpets.dialog.rename.button.cancel")),
            player.resolve(i18n("mcpets.dialog.rename.button.cancel_tooltip")),
            BUTTON_WIDTH,
            DialogAction.customClick(
                { _, _ -> triggerDone(onDone) },
                ClickCallback.Options.builder().uses(1).build()
            )
        )

        return Dialog.create { builder ->
            builder.empty()
                .base(
                    DialogBase.builder(player.resolve(i18n("mcpets.dialog.rename.title", pet.displayName(false))))
                        .canCloseWithEscape(true)
                        .afterAction(DialogBase.DialogAfterAction.CLOSE)
                        .body(
                            listOf(
                                DialogBody.plainMessage(
                                    player.resolve(i18n("mcpets.dialog.rename.body", maxNameLength))
                                )
                            )
                        )
                        .inputs(
                            listOf(
                                DialogInput.text(
                                    INPUT_KEY,
                                    player.resolve(i18n("mcpets.dialog.rename.input_label"))
                                )
                                    .labelVisible(true)
                                    .initial(initialName)
                                    .maxLength(inputMaxLength)
                                    .width(INPUT_WIDTH)
                                    .build()
                            )
                        )
                        .build()
                )
                .type(
                    DialogType.multiAction(
                        listOf(confirmButton, resetButton),
                        cancelButton,
                        2
                    )
                )
        }
    }

    private fun handleConfirm(
        view: DialogResponseView,
        audience: Audience,
        pet: Pet,
        onDone: (suspend () -> Unit)?
    ) {
        val player = audience as? Player ?: return
        runOnMain {
            if (!GlobalConfig.getInstance().isNameable) {
                MCPets.getLog().info("[MCPets] Rename confirm aborted for ${player.name} (pet=${pet.id}): GlobalConfig.isNameable is false")
                player.sendMessage(i18n("mcpets.dialog.rename.error.disabled"))
                return@runOnMain
            }

            if (!canRenamePet(player, pet)) {
                MCPets.getLog().info("[MCPets] Rename confirm aborted for ${player.name} (pet=${pet.id}): missing pet permission (${pet.permission})")
                player.sendMessage(i18n("mcpets.dialog.rename.error.no_permission"))
                return@runOnMain
            }

            val sanitized = view.getText(INPUT_KEY)
                .orEmpty()
                .trim()
                .replace("'", "")
                .replace(";;", ";")
                .replace(";;;", ";")

            if (sanitized.isEmpty()) {
                player.sendMessage(i18n("mcpets.dialog.rename.error.empty"))
                triggerDone(onDone)
                return@runOnMain
            }

            val removeTag = Utils.stripColors(Language.TAG_TO_REMOVE_NAME.message)
            if (Utils.stripColors(sanitized).equals(removeTag, ignoreCase = true)) {
                resetPetName(player, pet)
                player.sendMessage(i18n("mcpets.dialog.rename.reset_success"))
                triggerDone(onDone)
                return@runOnMain
            }

            val blacklistedWord = Utils.isInBlackList(sanitized)
            if (blacklistedWord != null) {
                player.sendMessage(i18n("mcpets.dialog.rename.error.blacklisted", blacklistedWord))
                triggerDone(onDone)
                return@runOnMain
            }

            val stripColor = !player.hasPermission(PPermission.COLOR.permission)
            val plainName = Utils.stripColors(sanitized).trim()
            if (plainName.isEmpty()) {
                player.sendMessage(i18n("mcpets.dialog.rename.error.empty"))
                triggerDone(onDone)
                return@runOnMain
            }

            val maxNameLength = GlobalConfig.getInstance().maxNameLength.coerceAtLeast(1)
            if (plainName.length > maxNameLength) {
                player.sendMessage(i18n("mcpets.dialog.rename.error.too_long", maxNameLength))
                triggerDone(onDone)
                return@runOnMain
            }

            val active = pet.activeInstanceFor(player)
            val appliedName = if (active != null && active.isStillHere()) {
                active.setDisplayName(sanitized, true, stripColor)
                active.currentName?.takeIf { it.isNotBlank() } ?: if (stripColor) plainName else sanitized
            } else {
                val storedName = if (stripColor) plainName else sanitized
                val pd = PlayerData.get(player.uniqueId)
                pd.mapOfRegisteredNames[pet.id] = storedName
                savePlayerData(player.uniqueId, pd)
                storedName
            }
            player.sendMessage(i18n("mcpets.dialog.rename.success", Utils.toComponent(appliedName)))
            triggerDone(onDone)
        }
    }

    private fun handleReset(
        audience: Audience,
        pet: Pet,
        onDone: (suspend () -> Unit)?
    ) {
        val player = audience as? Player ?: return
        runOnMain {
            if (!GlobalConfig.getInstance().isNameable) {
                MCPets.getLog().info("[MCPets] Rename reset aborted for ${player.name} (pet=${pet.id}): GlobalConfig.isNameable is false")
                player.sendMessage(i18n("mcpets.dialog.rename.error.disabled"))
                return@runOnMain
            }

            if (!canRenamePet(player, pet)) {
                MCPets.getLog().info("[MCPets] Rename reset aborted for ${player.name} (pet=${pet.id}): missing pet permission (${pet.permission})")
                player.sendMessage(i18n("mcpets.dialog.rename.error.no_permission"))
                return@runOnMain
            }

            resetPetName(player, pet)
            player.sendMessage(i18n("mcpets.dialog.rename.reset_success"))
            triggerDone(onDone)
        }
    }

    private fun resetPetName(player: Player, pet: Pet) {
        val active = pet.activeInstanceFor(player)
        if (active != null && active.isStillHere()) {
            active.setDisplayName(Language.TAG_TO_REMOVE_NAME.message, true, false)
        } else {
            val pd = PlayerData.get(player.uniqueId)
            pd.mapOfRegisteredNames.remove(pet.id)
            savePlayerData(player.uniqueId, pd)
        }
    }

    private fun savePlayerData(uuid: UUID, pd: PlayerData) {
        if (GlobalConfig.getInstance().isDatabaseSupport) {
            Databases.savePlayerDataAsync(uuid)
        } else {
            pd.save()
        }
    }

    private fun canRenamePet(player: Player, pet: Pet): Boolean {
        if (!pet.isCheckPermission) return true
        val permission = pet.permission?.takeIf { it.isNotBlank() } ?: return true
        return player.hasPermission(permission)
    }

    private fun resolveInitialName(
        player: Player,
        pet: Pet,
        active: Pet?,
        hasColorPermission: Boolean,
        inputMaxLength: Int
    ): String {
        val currentNickname = pet.resolveNicknameFor(player, active)
        val raw = if (currentNickname != null) {
            if (hasColorPermission) currentNickname else Utils.stripColors(currentNickname)
        } else {
            PlainTextComponentSerializer.plainText().serialize(player.resolve(pet.displayName(false)))
        }
        return raw.replace("\r", "").replace("\n", "").take(inputMaxLength)
    }

    private fun triggerDone(onDone: (suspend () -> Unit)?) {
        if (onDone != null) {
            mcPetsScope.launch { onDone() }
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Bukkit.isPrimaryThread()) {
            block()
        } else {
            Bukkit.getScheduler().runTask(JavaPlugin.getPlugin(MCPets::class.java), Runnable(block))
        }
    }

    private fun Player.resolve(component: Component): Component {
        return try {
            GlobalTranslator.render(component, locale())
        } catch (t: Throwable) {
            MCPets.getLog().log(Level.WARNING, "[MCPets] Failed to resolve i18n component for $name, using fallback", t)
            component
        }
    }
}
