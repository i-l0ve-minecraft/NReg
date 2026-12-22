package org.il0veminecraft.nreg;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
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
    private final Path file;
    private YamlConfig config = YamlConfig.loadText("");

    public WhitelistManager(NReg plugin) {
        this.plugin = plugin;
        this.file = plugin.getDataFolder().resolve("whitelist.yml");
    }

    public void load() {
        if (!Files.exists(file)) {
            plugin.saveResource("whitelist.yml", false);
        }
        try {
            config = Files.exists(file) ? YamlConfig.load(file) : YamlConfig.loadText("");
        } catch (IOException e) {
            plugin.getLogger().error("Не удалось загрузить whitelist.yml: {}", e.getMessage());
            config = YamlConfig.loadText("");
        }
    }

    public void reload() {
        load();
    }

    public void save() {
        try {
            config.save(file);
        } catch (IOException e) {
            plugin.getLogger().error("Не удалось сохранить whitelist.yml: {}", e.getMessage());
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
