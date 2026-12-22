package org.il0veminecraft.nReg;

import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Управляет whitelist.yml:
 *   enabled: true/false
 *   players: [ник|UUID, ...]
 */
public class WhitelistManager {

    private final NReg plugin;
    private final File file;
    private FileConfiguration config;

    public WhitelistManager(NReg plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "whitelist.yml");
    }

    public void load() {
        if (!file.exists()) {
            try {
                file.getParentFile().mkdirs();
                plugin.saveResource("whitelist.yml", false);
            } catch (Exception e) {
                plugin.getLogger().severe("Не удалось создать whitelist.yml: " + e.getMessage());
            }
        }
        config = YamlConfiguration.loadConfiguration(file);
    }

    public void reload() {
        load();
    }

    public void save() {
        try {
            config.save(file);
        } catch (IOException e) {
            plugin.getLogger().severe("Не удалось сохранить whitelist.yml: " + e.getMessage());
        }
    }

    public boolean isEnabled() {
        return config.getBoolean("enabled", false);
    }

    public void setEnabled(boolean value) {
        config.set("enabled", value);
        save();
    }

    public List<String> getPlayers() {
        return config.getStringList("players");
    }

    public int size() {
        return getPlayers().size();
    }

    /**
     * Разрешён ли вход игроку.
     * Если whitelist выключен — разрешён всегда.
     */
    public boolean isAllowed(String name, UUID uuid) {
        if (!isEnabled()) return true;

        String lowerName = name.toLowerCase(Locale.ROOT);
        String uuidStr = uuid.toString().toLowerCase(Locale.ROOT);

        for (String entry : getPlayers()) {
            if (entry == null || entry.isEmpty()) continue;
            String e = entry.toLowerCase(Locale.ROOT);
            if (e.equals(lowerName) || e.equals(uuidStr)) return true;
        }
        return false;
    }

    public boolean add(String entry) {
        List<String> list = new ArrayList<>(getPlayers());
        for (String s : list) {
            if (s.equalsIgnoreCase(entry)) return false;
        }
        list.add(entry);
        config.set("players", list);
        save();
        return true;
    }

    public boolean remove(String entry) {
        List<String> list = new ArrayList<>(getPlayers());
        boolean removed = list.removeIf(s -> s.equalsIgnoreCase(entry));
        if (removed) {
            config.set("players", list);
            save();
        }
        return removed;
    }
}