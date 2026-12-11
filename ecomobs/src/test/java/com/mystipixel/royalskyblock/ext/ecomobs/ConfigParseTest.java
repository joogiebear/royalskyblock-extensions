package com.mystipixel.royalskyblock.ext.ecomobs;

import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;

// A typo in config.yml must never fall back to the defaults, which would switch scaling back on.
class ConfigParseTest {

    private static final Logger LOGGER = Logger.getLogger("test");

    @TempDir
    Path dir;

    @Test
    void readsAGoodFile() throws IOException {
        File file = write("strength:\n  enabled: false\n  max-multiplier: 3.0\n");
        FileConfiguration loaded = ExtensionConfig.parse(file, null, LOGGER);
        assertFalse(loaded.getBoolean("strength.enabled", true));
        assertEquals(3.0, loaded.getDouble("strength.max-multiplier"));
    }

    @Test
    void aBrokenFileKeepsThePreviousSettings() throws IOException {
        YamlConfiguration previous = new YamlConfiguration();
        previous.set("strength.enabled", false);
        File file = write("strength:\n\tenabled: true\n");
        assertSame(previous, ExtensionConfig.parse(file, previous, LOGGER));
    }

    @Test
    void aBrokenFileAtStartupLeavesScalingOff() throws IOException {
        File file = write("strength:\n\tenabled: true\n");
        assertFalse(ExtensionConfig.parse(file, null, LOGGER).getBoolean("strength.enabled", true));
    }

    private File write(String text) throws IOException {
        Path file = dir.resolve("config.yml");
        Files.writeString(file, text);
        return file.toFile();
    }
}
