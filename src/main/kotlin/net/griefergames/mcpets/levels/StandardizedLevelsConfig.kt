package net.griefergames.mcpets.levels

import fr.nocsy.mcpets.MCPets
import org.bukkit.configuration.file.YamlConfiguration
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.math.pow

data class StandardizedLevelsConfig(
    val levelCap: Int,
    val xpBase: Double,
    val xpGrowth: Double,
    val levelName: String?,
) {
    private val thresholds: DoubleArray = buildThresholds(levelCap, xpBase, xpGrowth)

    val capThreshold: Double
        get() = thresholds[levelCap]

    fun thresholdForLevel(levelNumber: Int): Double {
        val clamped = levelNumber.coerceIn(1, levelCap)
        return thresholds[clamped]
    }

    fun formatLevelName(levelNumber: Int, existingName: String?): String {
        val template = levelName?.takeIf { it.isNotBlank() }
        if (template != null) {
            return template.replace("{level}", levelNumber.toString())
        }
        return existingName?.takeIf { it.isNotBlank() } ?: "Level $levelNumber"
    }

    companion object {
        const val RESOURCE_PATH = "gg/levels.yml"
        const val DEFAULT_LEVEL_CAP = 20
        const val DEFAULT_XP_BASE = 100.0
        const val DEFAULT_XP_GROWTH = 1.15
        const val DEFAULT_LEVEL_NAME = "Level {level}"

        fun load(plugin: MCPets): StandardizedLevelsConfig {
            val file = File(plugin.dataFolder, RESOURCE_PATH)
            ensureDefaultFile(plugin, file)

            val yaml = YamlConfiguration.loadConfiguration(file)

            val rawCap = yaml.getInt("levelCap", DEFAULT_LEVEL_CAP)
            val levelCap = if (rawCap >= 1) {
                rawCap
            } else {
                plugin.logger.warning("[MCPets] Invalid levelCap=$rawCap in $RESOURCE_PATH; using default $DEFAULT_LEVEL_CAP.")
                DEFAULT_LEVEL_CAP
            }

            val rawBase = yaml.getDouble("xp.base", DEFAULT_XP_BASE)
            val xpBase = if (rawBase.isFinite() && rawBase > 0.0) {
                rawBase
            } else {
                plugin.logger.warning("[MCPets] Invalid xp.base=$rawBase in $RESOURCE_PATH; using default $DEFAULT_XP_BASE.")
                DEFAULT_XP_BASE
            }

            val rawGrowth = yaml.getDouble("xp.growth", DEFAULT_XP_GROWTH)
            val xpGrowth = if (rawGrowth.isFinite() && rawGrowth > 0.0) {
                rawGrowth
            } else {
                plugin.logger.warning("[MCPets] Invalid xp.growth=$rawGrowth in $RESOURCE_PATH; using default $DEFAULT_XP_GROWTH.")
                DEFAULT_XP_GROWTH
            }

            val rawName = if (yaml.contains("levelName")) {
                yaml.getString("levelName")
            } else {
                DEFAULT_LEVEL_NAME
            }
            val levelName = rawName?.takeIf { it.isNotBlank() }

            return StandardizedLevelsConfig(
                levelCap = levelCap,
                xpBase = xpBase,
                xpGrowth = xpGrowth,
                levelName = levelName,
            )
        }

        internal fun buildThresholds(levelCap: Int, xpBase: Double, xpGrowth: Double): DoubleArray {
            val result = DoubleArray(levelCap + 1)
            result[1] = 0.0
            var cumulative = 0.0
            for (level in 2..levelCap) {
                val rawStep = xpBase * xpGrowth.pow(level - 2)
                val step = if (rawStep.isFinite() && rawStep < MAX_SAFE_STEP) {
                    maxOf(1L, Math.round(rawStep)).toDouble()
                } else {
                    MAX_SAFE_STEP
                }
                cumulative += step
                result[level] = cumulative
            }
            return result
        }

        private fun ensureDefaultFile(plugin: MCPets, target: File) {
            if (target.exists()) return
            target.parentFile?.mkdirs()
            val resource = plugin.getResource(RESOURCE_PATH)
            if (resource != null) {
                resource.use { input ->
                    Files.copy(input, target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            } else {
                plugin.logger.warning("[MCPets] Default resource $RESOURCE_PATH not found; using built-in defaults.")
            }
        }

        private const val MAX_SAFE_STEP = 1e12
    }
}
