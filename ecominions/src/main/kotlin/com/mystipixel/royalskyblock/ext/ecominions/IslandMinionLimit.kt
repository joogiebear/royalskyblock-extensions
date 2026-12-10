package com.mystipixel.royalskyblock.ext.ecominions

import com.mystipixel.royalskyblock.RoyalSkyblockPlugin
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.entity.Player
import org.bukkit.event.Cancellable
import org.bukkit.event.Event
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.plugin.Plugin
import com.willfp.eco.core.data.ServerProfile
import com.willfp.eco.core.data.keys.PersistentDataKey
import java.util.UUID
import java.util.logging.Logger

/**
 * Caps the minions on each island at `island-limit.base` plus the island's minions upgrade value, so each
 * profile's island has its own cap shared by everyone on it.
 *
 * EcoMinions' own per-island limit reads the island owner's permissions in whatever world the owner stands
 * in, which can't tell one profile's island from another's, and its per-player limit counts every profile
 * together. This listens to `MinionPlaceEvent` and cancels a placement that would go over the island's cap.
 */
object IslandMinionLimit {

    private const val API = "com.exanthiax.ecominions.api.EcoMinionsApi"
    private const val PLACE_EVENT = "com.exanthiax.ecominions.api.event.MinionPlaceEvent"

    private object Listening : Listener

    /** True once the listener is registered. Call after every plugin has enabled. */
    fun register(owner: Plugin, settings: ConfigurationSection?, logger: Logger): Boolean {
        if (settings == null || !settings.getBoolean("enabled", true)) {
            return false
        }
        val ecoMinions = Bukkit.getPluginManager().getPlugin("EcoMinions") ?: return false
        val loader = ecoMinions.javaClass.classLoader
        val apiClass = Class.forName(API, false, loader)
        val api = apiClass.getMethod("getOrNull").invoke(null) ?: return false
        val minions = apiClass.getMethod("minions").invoke(api)
        // resolve off the declared API types: the runtime classes may be non-public and reject the call
        val all = Class.forName("com.exanthiax.ecominions.api.minion.MinionsManager", false, loader).getMethod("all")
        val minionClass = Class.forName("com.exanthiax.ecominions.api.minion.Minion", false, loader)
        val minionLocation = minionClass.getMethod("getLocation")
        val minionUuid = minionClass.getMethod("getUuid")
        val namespace = ecoMinions.name.lowercase()

        @Suppress("UNCHECKED_CAST")
        val eventClass = Class.forName(PLACE_EVENT, false, loader) as Class<out Event>
        val getLocation = eventClass.getMethod("getLocation")
        val getPlayer = eventClass.getMethod("getPlayer")
        val base = settings.getInt("base", 5).coerceAtLeast(0)
        val upgrade = settings.getString("upgrade", "minions")?.takeIf { it.isNotBlank() }
        val message = settings.getString("message", "")

        Bukkit.getPluginManager().registerEvent(eventClass, Listening, EventPriority.HIGH, { _, event ->
            if (!eventClass.isInstance(event) || (event as Cancellable).isCancelled) {
                return@registerEvent
            }
            try {
                val location = getLocation.invoke(event) as Location
                val limit = limitAt(location, base, upgrade) ?: return@registerEvent
                val island = RoyalSkyblockPlugin.get().islands().getIslandByWorld(location.world!!)!!
                val world = location.world
                // loaded minions only cover chunks that are loaded now; EcoMinions' saved island index also
                // has those in unloaded chunks, so count the union of both
                val ids = HashSet<UUID>()
                for (minion in all.invoke(minions) as Collection<*>) {
                    if (minion != null && (minionLocation.invoke(minion) as? Location)?.world == world) {
                        ids.add(minionUuid.invoke(minion) as UUID)
                    }
                }
                ids.addAll(indexed(namespace, island.id().toString()))
                val placed = ids.size
                if (placed >= limit) {
                    event.isCancelled = true
                    val player = getPlayer.invoke(event) as? Player
                    if (player != null && !message.isNullOrBlank()) {
                        player.sendMessage(com.mystipixel.royalskyblock.util.Text.color(
                            message.replace("%limit%", limit.toString())))
                    }
                }
            } catch (failed: Exception) {
                logger.warning("Could not check the island minion limit: $failed")
            }
        }, owner, true)
        return true
    }

    // the minions EcoMinions has recorded on this island (entries "provider|island|minion" in its server data)
    private fun indexed(namespace: String, islandId: String): List<UUID> {
        val key = indexKey(namespace) ?: return emptyList()
        @Suppress("UNCHECKED_CAST")
        val entries = ServerProfile.load().read(key as PersistentDataKey<Any>) as? List<*> ?: return emptyList()
        val prefix = "${IslandHook.ID}|$islandId|"
        return entries.mapNotNull { entry ->
            (entry as? String)?.takeIf { it.startsWith(prefix) }
                ?.let { runCatching { UUID.fromString(it.substring(prefix.length)) }.getOrNull() }
        }
    }

    private var key: PersistentDataKey<*>? = null

    private fun indexKey(namespace: String): PersistentDataKey<*>? {
        key?.let { return it }
        key = PersistentDataKey.values().firstOrNull { it.key.namespace == namespace && it.key.key == "island_minions" }
        return key
    }

    // the island's cap, or null where RoyalSkyblock has no island (EcoMinions' own limits decide there)
    private fun limitAt(location: Location, base: Int, upgrade: String?): Int? {
        val host = RoyalSkyblockPlugin.get()
        val island = host.islands().getIslandByWorld(location.world ?: return null) ?: return null
        if (upgrade == null) {
            return base
        }
        val def = host.upgrades().get(upgrade) ?: return base
        return base + def.valueAt(island.upgradeTier(def.key())).toInt()
    }
}
