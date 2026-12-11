package com.mystipixel.royalskyblock.ext.ecomobs;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.logging.Logger;

// Reading this extension's config.yml, apart from the Extension so it can be tested without eco.
final class ExtensionConfig {

    private ExtensionConfig() {
    }

    /**
     * The file's settings. A file that does not parse never falls back to the defaults, which would quietly
     * switch scaling back on: on a reload the previous settings stay, and at startup scaling stays off until
     * the file is fixed. Either way it is logged as SEVERE.
     */
    static FileConfiguration parse(File file, FileConfiguration previous, Logger logger) throws IOException {
        YamlConfiguration loaded = new YamlConfiguration();
        try {
            loaded.load(file);
            return loaded;
        } catch (InvalidConfigurationException broken) {
            if (previous != null) {
                logger.severe(file + " could not be read, so the previous settings stay in use until it is fixed: "
                        + broken.getMessage());
                return previous;
            }
            logger.severe(file + " could not be read, so mob strength scaling is off until it is fixed: "
                    + broken.getMessage());
            YamlConfiguration off = new YamlConfiguration();
            off.set("strength.enabled", false);
            return off;
        }
    }
}
