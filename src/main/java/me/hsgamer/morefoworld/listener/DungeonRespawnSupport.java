package me.hsgamer.morefoworld.listener;

import io.github.projectunified.minelib.plugin.base.BasePlugin;
import io.github.projectunified.minelib.plugin.listener.ListenerComponent;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;

/** Keeps optional MythicDungeons classes out of the normal no-dungeon loading path. */
public final class DungeonRespawnSupport implements ListenerComponent {
    private final BasePlugin plugin;
    private DungeonRespawnListener listener;

    public DungeonRespawnSupport(BasePlugin plugin) { this.plugin = plugin; }
    @Override public BasePlugin getPlugin() { return plugin; }

    @Override public void enable() {
        File file = new File(plugin.getDataFolder(), "dungeon-respawn.yml");
        if (!file.exists()) plugin.saveResource("dungeon-respawn.yml", false);
        var config = YamlConfiguration.loadConfiguration(file);
        if (!config.getBoolean("enabled", true)
                || !Bukkit.getPluginManager().isPluginEnabled("MythicDungeons")) return;
        try {
            listener = new DungeonRespawnListener(plugin,
                    Math.clamp(config.getLong("delay-ticks", 1), 1, 20),
                    config.getBoolean("debug", false));
            listener.enable();
        } catch (LinkageError error) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE,
                    "地牢重生接口不兼容，未启用该兼容模块；普通重生规则保持原样。", error);
        }
    }

    @Override public void disable() {
        if (listener != null) listener.disable();
        listener = null;
    }
}
