package net.griefergames.mcpets

import fr.nocsy.mcpets.MCPets
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import net.griefergames.cluster.primitive.cluster.ClusterManager
import net.griefergames.mcpets.active.ClusterActivePetListener
import net.griefergames.mcpets.active.ClusterActivePetStore
import net.griefergames.mcpets.levels.StandardizedLevelManager
import net.griefergames.mcpets.mode.PetModeListener
import net.griefergames.mcpets.mode.PetModeService
import net.griefergames.mcpets.mode.PetModeStore
import net.griefergames.mcpets.plotsquared.PlotSquaredPetMetadataListener
import net.griefergames.mcpets.plotsquared.PlotSquaredPets
import net.griefergames.mcpets.plotsquared.PlotSquaredPetsListener
import net.griefergames.mcpets.ui.PetInteractionListener
import net.griefergames.singularity.i18n.util.importBreakdownLocale
import org.bukkit.Bukkit
import org.bukkit.event.HandlerList
import java.util.concurrent.ForkJoinPool
import java.util.logging.Level

lateinit var mcPetsScope: CoroutineScope
internal var petModeService: PetModeService? = null

class MCPetsPluginInjector(
    private val plugin: MCPets
) {

    private var activePetListener: ClusterActivePetListener? = null
    private var plotSquaredPetsListener: PlotSquaredPetsListener? = null
    private var plotSquaredPetMetadataListener: PlotSquaredPetMetadataListener? = null
    private var levelManager: StandardizedLevelManager? = null
    private var petModeListener: PetModeListener? = null
    private var petInteractionListener: PetInteractionListener? = null

    fun onLoad() {
        val dis = ForkJoinPool().asCoroutineDispatcher()
        mcPetsScope = CoroutineScope(dis + CoroutineExceptionHandler { context, throwable ->
            plugin.logger.log(Level.SEVERE, "§cError in Pet-Context $context", throwable)
        } + SupervisorJob())
        if (Bukkit.getPluginManager().getPlugin("PlotSquared") != null) {
            try {
                PlotSquaredPets.registerFlags()
                plugin.logger.info("[MCPets] Registered PlotSquared flags: pets, pet-damage")
            } catch (throwable: Throwable) {
                plugin.logger.warning("[MCPets] PlotSquared flag registration failed: ${throwable.message}")
            }
        }

        try {
            val localeResource = plugin.getResource("data/mcpets/locales/de.json")
            if(localeResource != null) {
                importBreakdownLocale(localeResource)
            }else{
                plugin.logger.warning("Locale file not found")
            }
        }catch (exception: Exception) {
            exception.printStackTrace()
        }

    }

    fun onEnable() {
        levelManager = StandardizedLevelManager(plugin).also { it.start() }
        enablePetModes()
        enablePetInteractionMenu()
        enableClusterHandoff()
        enablePlotSquaredPets()
    }

    fun onPetsLoaded() {
        levelManager?.onPetsLoaded()
    }

    fun onPlayerDataLoaded() {
        levelManager?.onPlayerDataLoaded()
    }

    fun onDisable() {
        levelManager?.stop()
        levelManager = null

        petModeListener?.stop()
        petModeListener = null
        petModeService = null

        petInteractionListener?.stop()
        petInteractionListener = null

        plotSquaredPetMetadataListener?.stop()
        plotSquaredPetMetadataListener = null

        plotSquaredPetsListener?.stop()
        plotSquaredPetsListener = null

        val listener = activePetListener ?: return
        try {
            listener.saveAllActiveOnDisable()
        } catch (throwable: Throwable) {
            plugin.logger.warning("[MCPets] Failed to flush active pets to cluster: ${throwable.message}")
        }
        HandlerList.unregisterAll(listener)
        activePetListener = null
    }

    private fun enablePetModes() {
        val service = PetModeService(PetModeStore(plugin))
        val listener = PetModeListener(plugin, service)
        listener.start()
        petModeService = service
        petModeListener = listener
    }

    private fun enablePetInteractionMenu() {
        val listener = PetInteractionListener(plugin)
        listener.start()
        petInteractionListener = listener
    }

    private fun enableClusterHandoff() {
        if (Bukkit.getPluginManager().getPlugin("ClusterConnect") == null) {
            plugin.logger.info("[MCPets] ClusterConnect not present — skipping cluster active-pet handoff.")
            return
        }
        // Next tick: ClusterConnect / Hazelcast may not be fully ready during onEnable.
        Bukkit.getScheduler().runTask(plugin, Runnable {
            if (activePetListener != null) return@Runnable
            try {
                ClusterManager.getInstance()
                val store = ClusterActivePetStore()
                val listener = ClusterActivePetListener(plugin, store)
                Bukkit.getPluginManager().registerEvents(listener, plugin)
                activePetListener = listener
                plugin.logger.info("[MCPets] Cluster active-pet handoff enabled (map=${ClusterActivePetStore.MAP_NAME}).")
            } catch (throwable: Throwable) {
                activePetListener = null
                plugin.logger.warning("[MCPets] Cluster active-pet handoff unavailable: ${throwable.message}")
            }
        })
    }

    private fun enablePlotSquaredPets() {
        if (Bukkit.getPluginManager().getPlugin("PlotSquared") == null) {
            return
        }
        try {
            val listener = PlotSquaredPetsListener(plugin)
            listener.start()
            plotSquaredPetsListener = listener
        } catch (throwable: Throwable) {
            plotSquaredPetsListener = null
            plugin.logger.warning("[MCPets] PlotSquared pets enforcement unavailable: ${throwable.message}")
        }
        try {
            val metadataListener = PlotSquaredPetMetadataListener(plugin)
            metadataListener.start()
            plotSquaredPetMetadataListener = metadataListener
        } catch (throwable: Throwable) {
            plotSquaredPetMetadataListener = null
            plugin.logger.warning("[MCPets] PlotSquared pet road metadata unavailable: ${throwable.message}")
        }
    }
}
