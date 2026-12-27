package at.esoren.vystormsnapshot.photo;

import at.esoren.vystormsnapshot.SnapshotPlugin;
import at.esoren.vystormsnapshot.TestCore;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import Vystorm.vystorm_core.lang.Lang;
import java.io.File;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A config.yml with a YAML error is never saved over, neither at start nor on /snapshot reload. Any thread. */
class BrokenConfigTest {
    static final String BROKEN = "camera:\n  enabled: true\n  material: SPYGLASS\n film PAPER\ncooldown-seconds: 5\n";

    @TempDir Path folder;
    /** Core's YAML part (0.91.0): reads config.yml strictly. */
    final Vystorm.vystorm_core.config.YamlFilesInterface yaml = spy(new Vystorm.vystorm_core.config.YamlFilesInterface() {});
    final List<LogRecord> logged = new ArrayList<>();

    /** The plugin with Bukkit's JavaPlugin config behaviour: reloadConfig() swallows parse errors and leaves an empty config. */
    SnapshotPlugin plugin() {
        SnapshotPlugin plugin = TestCore.snapshot(CALLS_REAL_METHODS);
        FileConfiguration[] config = {null};
        File file = folder.resolve("config.yml").toFile();
        Logger logger = Logger.getAnonymousLogger();
        logger.setUseParentHandlers(false);
        logger.addHandler(new Handler() {
            @Override public void publish(LogRecord record) { logged.add(record); }
            @Override public void flush() { }
            @Override public void close() { }
        });
        doReturn(folder.toFile()).when(plugin.host).getDataFolder();
        doReturn(logger).when(plugin.host).getLogger();
        doAnswer(call -> { config[0] = bukkitLoad(file); return null; }).when(plugin.host).reloadConfig();
        doAnswer(call -> { if (config[0] == null) config[0] = bukkitLoad(file); return config[0]; }).when(plugin.host).getConfig();
        doAnswer(call -> { config[0].save(file); return null; }).when(plugin.host).saveConfig();
        var core = TestCore.api();
        var data = mock(Vystorm.vystorm_core._coreMethods.dataStorage.DataStorageInterface.class);
        when(core.data()).thenReturn(data);
        when(data.yaml()).thenReturn(yaml);
        try { set(plugin, "core", core); } catch (Exception failure) { throw new IllegalStateException(failure); }
        return plugin;
    }

    /** YamlConfiguration.loadConfiguration without a server: a parse error leaves an empty config (Bukkit only logs it). */
    static YamlConfiguration bukkitLoad(File file) {
        YamlConfiguration config = new YamlConfiguration();
        try { config.load(file); } catch (Exception ignored) { }
        return config;
    }

    @Test void givenBrokenConfig_whenStartAndReloadReadIt_thenTheFileStaysByteIdenticalAndTheErrorIsLoggedOnce() throws Exception {
        Path file = folder.resolve("config.yml");
        Files.writeString(file, BROKEN, StandardCharsets.UTF_8);
        byte[] before = Files.readAllBytes(file);
        SnapshotPlugin plugin = plugin();
        for (boolean reload : new boolean[]{false, true}) {
            logged.clear();
            String problem = SnapshotSettings.readConfig(yaml, plugin.host);
            assertNotNull(problem, "the error is reported");
            assertArrayEquals(before, Files.readAllBytes(file), "config.yml was changed (reload=" + reload + ")");
            assertEquals(1, logged.stream().filter(r -> r.getLevel() == Level.SEVERE).count(), "one SEVERE line per load");
            assertTrue(logged.getFirst().getMessage().contains("line 4, column"), logged.getFirst().getMessage());
        }
        verify(plugin.host, never()).saveConfig();
        verify(yaml, times(2)).safeReload(plugin.host);
    }

    @Test void givenValidConfigWithoutCaptionLength_whenRead_thenTheDefaultIsStillAdded() throws Exception {
        Path file = folder.resolve("config.yml");
        Files.writeString(file, "cooldown-seconds: 5\n", StandardCharsets.UTF_8);
        assertNull(SnapshotSettings.readConfig(yaml, plugin().host));
        assertEquals(80, YamlConfiguration.loadConfiguration(file.toFile()).getInt("captions.max-length"));
    }

    @Test void givenBrokenConfig_whenAdminReloads_thenTheAnswerNamesLineAndColumnAndTheSettingsStay() throws Exception {
        Path file = folder.resolve("config.yml");
        Files.writeString(file, BROKEN, StandardCharsets.UTF_8);
        SnapshotPlugin plugin = plugin();
        Lang lang = mock(Lang.class);
        set(plugin, "lang", lang);
        plugin.settings.configLoaded = true;
        plugin.settings.captionMax = 42;
        CommandSender admin = mock(CommandSender.class);
        plugin.reload(admin);
        verify(lang).send(eq(admin), eq("config-error"), eq("problem"), argThat(p -> p.toString().startsWith("line 4, column ")));
        verify(lang, never()).send(admin, "reloaded");
        assertEquals(42, plugin.settings.captionMax, "the last good settings stay active");
        for (String code : List.of("en", "de", "fr", "es", "nl", "pl", "id", "ja", "ko", "tr", "vi", "el", "it", "pt_br", "ru", "zh_cn"))
            assertTrue(YamlConfiguration.loadConfiguration(new File("src/main/resources/lang/" + code + ".yml")).getString("config-error", "").contains("{problem}"), code);
    }

    @Test void givenBrokenAlbumYaml_whenRepairIsAsked_thenLineColumnAndProblemAreNamedAndTheRowsStay() throws Exception {
        Path file = folder.resolve("album.yml");
        var album = new at.esoren.vystormsnapshot.ui.Album(file, Logger.getAnonymousLogger(),
                Vystorm.vystorm_core._coreMethods.dataStorage.AtomicFilesInterface.DEFAULT, Vystorm.vystorm_core.compat.PlatformCompatInterface.DEFAULT);
        var owner = java.util.UUID.randomUUID();
        album.add(new at.esoren.vystormsnapshot.ui.Album.Entry(1, owner, "Pat", "world", "", "", ""));
        Files.writeString(file, BROKEN, StandardCharsets.UTF_8);
        var failure = assertThrows(org.bukkit.configuration.InvalidConfigurationException.class, () -> album.reloadRepaired(yaml));
        assertTrue(failure.getMessage().matches("line 4, column \\d+: .+"), failure.getMessage());
        verify(yaml).loadStrict(file.toFile());
        assertEquals(owner, album.entry(1).photographer(), "the live rows stay");
        Files.delete(file);
        assertThrows(java.io.FileNotFoundException.class, () -> album.reloadRepaired(yaml), "a missing file is no empty album");
        assertEquals(owner, album.entry(1).photographer());
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field field = SnapshotPlugin.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}
