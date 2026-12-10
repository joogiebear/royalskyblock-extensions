package com.mystipixel.royalskyblock.ext.ecominions

import com.mystipixel.royalskyblock.RoyalSkyblockPlugin
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.OfflinePlayer
import org.bukkit.event.Event
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.scheduler.BukkitTask
import com.willfp.eco.core.EcoPlugin
import java.lang.reflect.Method
import java.util.UUID
import java.util.logging.Logger

/**
 * Minions belong to the island, not to whoever placed them: when a coop member leaves or is kicked, the
 * minions they placed stay where they are and pass to the island's owner, so they keep working for the
 * players still on it.
 *
 * Checked when a minion loads (an island that was unloaded when the member left) and every few seconds
 * for loaded islands, so it needs no event from RoyalSkyblock and also settles minions left by members
 * who were removed before this was installed.
 *
 * eco's reload cancels every task of the host and then re-runs its create-tasks step, so the sweep is
 * started again from [EcoPlugin.onCreateTasks]; a timer started only once dies at the first reload (the
 * one eco runs at startup included).
 */
object CoopMinions {

    private const val API = "com.exanthiax.ecominions.api.EcoMinionsApi"
    private const val LOAD_EVENT = "com.exanthiax.ecominions.api.event.MinionLoadEvent"
    private const val SWEEP_TICKS = 100L

    private object Listening : Listener

    private var sweep: BukkitTask? = null

    private class Access(
        val minions: Any,
        val all: Method,
        val setOwner: Method,
        val getOwner: Method,
        val getLocation: Method,
    )

    /** True once registered. Call after every plugin has enabled. */
    fun register(owner: EcoPlugin, logger: Logger): Boolean {
        val ecoMinions = Bukkit.getPluginManager().getPlugin("EcoMinions") ?: return false
        val loader = ecoMinions.javaClass.classLoader
        val apiClass = Class.forName(API, false, loader)
        val api = apiClass.getMethod("getOrNull").invoke(null) ?: return false
        // resolve off the declared API types: the runtime classes may be non-public and reject the call
        val managerClass = Class.forName("com.exanthiax.ecominions.api.minion.MinionsManager", false, loader)
        val minionClass = Class.forName("com.exanthiax.ecominions.api.minion.Minion", false, loader)
        val access = Access(
            minions = apiClass.getMethod("minions").invoke(api),
            all = managerClass.getMethod("all"),
            setOwner = managerClass.getMethod("setOwner", minionClass, OfflinePlayer::class.java),
            getOwner = minionClass.getMethod("getOwner"),
            getLocation = minionClass.getMethod("getLocation"),
        )

        @Suppress("UNCHECKED_CAST")
        val loadEvent = Class.forName(LOAD_EVENT, false, loader) as Class<out Event>
        val getMinion = loadEvent.getMethod("getMinion")
        Bukkit.getPluginManager().registerEvent(loadEvent, Listening, EventPriority.MONITOR, { _, event ->
            if (loadEvent.isInstance(event)) {
                settle(access, getMinion.invoke(event) ?: return@registerEvent, logger)
            }
        }, owner)

        startSweep(owner, access, logger)
        owner.onCreateTasks { startSweep(owner, access, logger) }
        return true
    }

    // (re)start the sweep; a reload has usually cancelled the previous one already
    private fun startSweep(owner: EcoPlugin, access: Access, logger: Logger) {
        sweep?.takeUnless { it.isCancelled }?.cancel()
        sweep = Bukkit.getScheduler().runTaskTimer(owner, Runnable {
            for (minion in access.all.invoke(access.minions) as Collection<*>) {
                if (minion != null) {
                    settle(access, minion, logger)
                }
            }
        }, SWEEP_TICKS, SWEEP_TICKS)
    }

    // hand a minion whose owner is no longer on its island to the island's owner
    private fun settle(access: Access, minion: Any, logger: Logger) {
        try {
            val location = access.getLocation.invoke(minion) as? Location ?: return
            val placedBy = access.getOwner.invoke(minion) as? UUID ?: return
            val host = RoyalSkyblockPlugin.get()
            val island = host.islands().getIslandByWorld(location.world ?: return) ?: return
            val profile = host.profiles().getProfile(island.profileId()) ?: return
            val islandOwner = profile.owner()
            if (placedBy == islandOwner || profile.isMember(placedBy)) {
                return
            }
            val heir = Bukkit.getOfflinePlayer(islandOwner)
            if (access.setOwner.invoke(access.minions, minion, heir) == true) {
                logger.info("A minion on island ${island.id()} placed by $placedBy, who is no longer on it, now"
                        + " belongs to the island owner ${heir.name ?: islandOwner}.")
            }
        } catch (failed: Exception) {
            logger.warning("Could not hand over a minion left by a former island member: $failed")
        }
    }
}
