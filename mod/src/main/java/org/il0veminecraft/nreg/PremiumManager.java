package org.il0veminecraft.nreg;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Управляет premusers.yml:
 *   - access.&lt;player&gt;.&lt;feature&gt; = true/false  (выдаёт админ)
 *   - state.&lt;player&gt;.&lt;feature&gt;  = true/false  (переключает игрок)
 */
public class PremiumManager {

    /** Реестр всех поддерживаемых премиум-функций. */
    public static final String FEATURE_RECONNECT_GRACE = "reconnect-grace";

    /** Множество всех фич для перечисления. */
    public static final Set<String> ALL_FEATURES = Set.of(
            FEATURE_RECONNECT_GRACE
    );

    /** Псевдонимы команд: /nr &lt;alias&gt; == /nr &lt;feature&gt;. */
    public static final Map<String, String> ALIASES = Map.of(
            "grace", FEATURE_RECONNECT_GRACE,
            "reconnect", FEATURE_RECONNECT_GRACE
    );

    private final NReg plugin;
    private final Path file;
    private YamlConfig config = YamlConfig.loadText("");

    public PremiumManager(NReg plugin) {
        this.plugin = plugin;
        this.file = plugin.getDataFolder().resolve("premusers.yml");
    }

    public void load() {
        if (!Files.exists(file)) {
            plugin.saveResource("premusers.yml", false);
        }
        try {
            config = Files.exists(file) ? YamlConfig.load(file) : YamlConfig.loadText("");
        } catch (IOException e) {
            plugin.getLogger().error("Не удалось загрузить premusers.yml: {}", e.getMessage());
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
            plugin.getLogger().error("Не удалось сохранить premusers.yml: {}", e.getMessage());
        }
    }

    /** Доступ выдан админом? */
    public boolean hasAccess(String playerName, String feature) {
        return config.getBoolean("access." + playerName + "." + feature, false);
    }

    /** Игрок сам не выключил? (по умолчанию — включено) */
    public boolean isEnabled(String playerName, String feature) {
        return config.getBoolean("state." + playerName + "." + feature, true);
    }

    /** Функция реально работает у игрока прямо сейчас. */
    public boolean isActive(String playerName, String feature) {
        return hasAccess(playerName, feature) && isEnabled(playerName, feature);
    }

    public void setEnabled(String playerName, String feature, boolean value) {
        config.set("state." + playerName + "." + feature, value);
        save();
    }

    public void setAccess(String playerName, String feature, boolean value) {
        config.set("access." + playerName + "." + feature, value);
        save();
    }

    /** Все фичи, к которым у игрока есть доступ. */
    public Set<String> getAccessibleFeatures(String playerName) {
        Set<String> result = new LinkedHashSet<>();
        for (String feature : ALL_FEATURES) {
            if (hasAccess(playerName, feature)) result.add(feature);
        }
        return result;
    }

    /** Нормализует имя функции (учитывает алиасы). null, если неизвестна. */
    public static String resolveFeature(String input) {
        if (input == null) return null;
        String lower = input.toLowerCase(Locale.ROOT);
        if (ALL_FEATURES.contains(lower)) return lower;
        return ALIASES.get(lower);
    }
}
