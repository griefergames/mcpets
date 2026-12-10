package net.griefergames.mcpets.mode

enum class PetCombatMode {
    ACTIVE,
    PASSIVE;

    fun toggled(): PetCombatMode = when (this) {
        ACTIVE -> PASSIVE
        PASSIVE -> ACTIVE
    }
}
