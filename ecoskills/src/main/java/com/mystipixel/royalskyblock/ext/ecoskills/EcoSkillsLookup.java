package com.mystipixel.royalskyblock.ext.ecoskills;

import com.mystipixel.royalskyblock.hooks.CombatLevelSource;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

// Reads one EcoSkills skill or stat for a player. Reflective because EcoSkills' POM pulls
// unresolvable NMS submodules; classes come from EcoSkills' own classloader. Failures are logged once
// per kind, not once per read.
final class EcoSkillsLookup implements CombatLevelSource {

    private static final AtomicBoolean LOGGED_WIRING = new AtomicBoolean();
    private static final AtomicBoolean LOGGED_READ = new AtomicBoolean();

    private final String elementId;
    private final int fallback;

    private Object registry;       // Skills.INSTANCE / Stats.INSTANCE
    private Method getByID;        // registry.getByID(String) -> element?
    private Method levelMethod;    // static EcoSkillsAPI.getXLevel(OfflinePlayer, element) -> int
    private Object element;        // resolved lazily
    private final boolean wired;
    private final Logger logger;
    // a read failed in a way retrying will not fix: answer the fallback from now on
    private volatile boolean broken;

    static EcoSkillsLookup skill(String skillId, int fallback, Logger logger) {
        return new EcoSkillsLookup("com.willfp.ecoskills.skills.Skills",
                "com.willfp.ecoskills.skills.Skill", "getSkillLevel", skillId, fallback, logger);
    }

    // getStatLevel includes modifier bonuses, so a stat granted by a talisman counts
    static EcoSkillsLookup stat(String statId, int fallback, Logger logger) {
        return new EcoSkillsLookup("com.willfp.ecoskills.stats.Stats",
                "com.willfp.ecoskills.stats.Stat", "getStatLevel", statId, fallback, logger);
    }

    private EcoSkillsLookup(String registryClass, String elementClass, String apiMethod,
                            String elementId, int fallback, Logger logger) {
        this.elementId = elementId;
        this.fallback = fallback;
        this.logger = logger;

        boolean ok;
        try {
            Plugin ecoSkills = Bukkit.getPluginManager().getPlugin("EcoSkills");
            if (ecoSkills == null) {
                throw new ClassNotFoundException("EcoSkills is not installed");
            }
            ClassLoader loader = ecoSkills.getClass().getClassLoader();
            Class<?> registryType = Class.forName(registryClass, true, loader);
            this.registry = registryType.getField("INSTANCE").get(null);
            this.getByID = registryType.getMethod("getByID", String.class);
            this.levelMethod = Class.forName("com.willfp.ecoskills.api.EcoSkillsAPI", true, loader)
                    .getMethod(apiMethod, OfflinePlayer.class, Class.forName(elementClass, true, loader));
            ok = true;
        } catch (Throwable notPresent) {
            ok = false;
            if (Bukkit.getPluginManager().getPlugin("EcoSkills") != null && LOGGED_WIRING.compareAndSet(false, true)) {
                logger.log(Level.SEVERE, "EcoSkills is installed but its API could not be read, so skill and "
                        + "stat levels from it are unavailable. Is this EcoSkills version supported?", notPresent);
            }
        }
        this.wired = ok;
    }

    // the element itself resolves later, in levelOf
    boolean wired() {
        return wired;
    }

    // The element is resolved on first read: EcoSkills registers its skills and stats during its own
    // enable, which can come after this is built.
    @Override
    public int levelOf(OfflinePlayer player) {
        if (!wired || broken || player == null) {
            return fallback;
        }
        try {
            if (element == null) {
                element = getByID.invoke(registry, elementId);
            }
            if (element == null) {
                return fallback;
            }
            return levelMethod.invoke(null, player, element) instanceof Integer level ? level : fallback;
        } catch (Throwable failed) {
            // an error thrown by EcoSkills itself may pass; a reflective one will not
            boolean fromEcoSkills = failed instanceof InvocationTargetException;
            if (!fromEcoSkills) {
                broken = true;
            }
            Throwable cause = fromEcoSkills && failed.getCause() != null ? failed.getCause() : failed;
            if (LOGGED_READ.compareAndSet(false, true)) {
                logger.log(Level.WARNING, "Could not read EcoSkills '" + elementId + "'; using " + fallback
                        + " instead (later read errors are not logged)", cause);
            }
            return fallback;
        }
    }
}
