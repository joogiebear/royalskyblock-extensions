package com.mystipixel.royalskyblock.ext.ecomobs;

import com.mystipixel.royalskyblock.hooks.IslandMobProvider;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Spawns EcoMobs custom mobs on behalf of RoyalSkyblock.
 *
 * <p>Reflective: {@code EcoMobs.getByID} is inherited from libreforge and can't be compiled against,
 * and it keeps this jar loadable without EcoMobs. Classes come from EcoMobs' own classloader because
 * the extension classloader only sees what the host declares. Spawns use the {@code COMMAND} reason.
 *
 * <p>If EcoMobs is enabled but reshaped, that is logged once, remembered, and {@link #available()} says
 * false, rather than every spawn quietly producing nothing.
 */
public final class EcoMobsProvider implements IslandMobProvider {

    static final String ID = "ecomobs";

    private final Logger logger;
    // stays null while EcoMobs is absent, so the next spawn retries once it is enabled
    private volatile Handles handles;
    // EcoMobs was enabled and its API could not be resolved: it will not change until a restart
    private volatile boolean unresolvable;
    // each kind of failure is logged once, not once per spawn
    private final AtomicBoolean loggedResolve = new AtomicBoolean();
    private final AtomicBoolean loggedSpawn = new AtomicBoolean();
    private final AtomicBoolean loggedUnknownMob = new AtomicBoolean();

    public EcoMobsProvider(Logger logger) {
        this.logger = logger;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public boolean available() {
        return Bukkit.getPluginManager().isPluginEnabled("EcoMobs") && handles() != null;
    }

    @Override
    public Entity spawn(String mobId, Location location) {
        try {
            Handles h = handles();
            if (h == null) {
                return null;
            }
            Object mob = h.getByID.invoke(h.registry, mobId);
            if (mob == null) {
                if (loggedUnknownMob.compareAndSet(false, true)) {
                    logger.warning("EcoMobs has no mob '" + mobId + "', so it was not spawned. Check the mob ids"
                            + " in island-mobs (later unknown ids are not logged).");
                }
                return null;
            }
            Object living = h.spawn.invoke(mob, location, h.command);
            if (living == null) {
                return null;
            }
            return h.getEntity.invoke(living) instanceof Entity resolved ? resolved : null;
        } catch (Throwable failed) {
            Throwable cause = failed instanceof InvocationTargetException wrapped && wrapped.getCause() != null
                    ? wrapped.getCause() : failed;
            if (loggedSpawn.compareAndSet(false, true)) {
                logger.log(Level.WARNING, "Could not spawn EcoMobs mob '" + mobId + "'; island mobs from EcoMobs"
                        + " may not appear (later spawn errors are not logged)", cause);
            }
            return null;
        }
    }

    private Handles handles() {
        Handles h = handles;
        if (h != null || unresolvable) {
            return h;
        }
        Plugin ecoMobs = Bukkit.getPluginManager().getPlugin("EcoMobs");
        if (ecoMobs == null || !ecoMobs.isEnabled()) {
            return null;                         // not cached: it may still enable
        }
        try {
            h = Handles.resolve(ecoMobs);
            handles = h;
            return h;
        } catch (Throwable reshaped) {
            unresolvable = true;
            if (loggedResolve.compareAndSet(false, true)) {
                logger.log(Level.SEVERE, "EcoMobs is installed but"
                        + " its API could not be read, so the 'ecomobs' island mob provider is unavailable until"
                        + " a restart. Is this EcoMobs version supported?", reshaped);
            }
            return null;
        }
    }

    private record Handles(Object registry, Method getByID, Method spawn, Object command, Method getEntity) {

        @SuppressWarnings({"unchecked", "rawtypes"})
        static Handles resolve(Plugin ecoMobs) throws ReflectiveOperationException {
            ClassLoader loader = ecoMobs.getClass().getClassLoader();
            Class<?> registryType = Class.forName("com.willfp.ecomobs.mob.EcoMobs", true, loader);
            Class<?> spawnReason = Class.forName("com.willfp.ecomobs.mob.SpawnReason", true, loader);
            Class<?> ecoMob = Class.forName("com.willfp.ecomobs.mob.EcoMob", true, loader);
            Class<?> livingMob = Class.forName("com.willfp.ecomobs.mob.LivingMob", true, loader);
            return new Handles(
                    registryType.getField("INSTANCE").get(null),
                    registryType.getMethod("getByID", String.class),
                    ecoMob.getMethod("spawn", Location.class, spawnReason),
                    Enum.valueOf((Class) spawnReason, "COMMAND"),
                    livingMob.getMethod("getEntity"));
        }
    }
}
