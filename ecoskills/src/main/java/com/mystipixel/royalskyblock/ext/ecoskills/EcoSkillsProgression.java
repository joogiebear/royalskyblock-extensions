package com.mystipixel.royalskyblock.ext.ecoskills;

import com.mystipixel.royalskyblock.api.ProgressionProvider;
import com.mystipixel.royalskyblock.hooks.CombatLevelSource;
import org.bukkit.Bukkit;
import org.jetbrains.annotations.Nullable;

import java.util.logging.Logger;

/**
 * EcoSkills as a RoyalSkyblock progression backend. Which skill counts as "combat" and which stat as
 * "intimidation" is RoyalSkyblock config, so this extension ships no config of its own.
 */
public final class EcoSkillsProgression implements ProgressionProvider {

    static final String ID = "ecoskills";

    private final Logger logger;
    // EcoSkills was installed and could not be wired: it will not change until a restart
    private volatile boolean unwirable;

    public EcoSkillsProgression(Logger logger) {
        this.logger = logger;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public boolean available() {
        return Bukkit.getPluginManager().isPluginEnabled("EcoSkills") && !unwirable;
    }

    /**
     * Null means EcoSkills can't be reached, never "no such skill": skills register during EcoSkills'
     * own enable, so checking the id here would flag healthy configs on every boot.
     */
    @Override
    public @Nullable CombatLevelSource skill(String skillId, int fallback) {
        return wiredOrNull(EcoSkillsLookup.skill(skillId, fallback, logger));
    }

    @Override
    public @Nullable CombatLevelSource stat(String statId, int fallback) {
        return wiredOrNull(EcoSkillsLookup.stat(statId, fallback, logger));
    }

    private @Nullable CombatLevelSource wiredOrNull(EcoSkillsLookup lookup) {
        if (lookup.wired()) {
            return lookup;
        }
        if (Bukkit.getPluginManager().isPluginEnabled("EcoSkills")) {
            unwirable = true;                    // installed but reshaped: say unavailable, not healthy
        }
        return null;
    }
}
