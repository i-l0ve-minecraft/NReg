package org.il0veminecraft.nReg;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;

public final class NReg extends JavaPlugin {

    private static NReg instance;
    private static final LegacyComponentSerializer LEGACY =
            LegacyComponentSerializer.legacyAmpersand();

    private AuthManager authManager;
    private PremiumManager premiumManager;
    private WhitelistManager whitelistManager;
    private FileConfiguration messagesConfig;
    private File messagesFile;

    @Override
    public void onEnable() {
        instance = this;

        log("&e╔══════════════════════════════════╗");
        log("&e║      &6NReg &7– &aЗагрузка           &e║");
        log("&e╚══════════════════════════════════╝");

        log("&7[1/6] &fЗагрузка конфигураций...");
        saveDefaultConfig();
        saveResource("messages.yml", false);
        saveResource("premusers.yml", false);
        saveResource("whitelist.yml", false);
        loadMessages();

        log("&7[2/6] &fИнициализация AuthManager...");
        authManager = new AuthManager(this);
        authManager.loadData();

        log("&7[3/6] &fИнициализация PremiumManager...");
        premiumManager = new PremiumManager(this);
        premiumManager.load();

        log("&7[4/6] &fИнициализация WhitelistManager...");
        whitelistManager = new WhitelistManager(this);
        whitelistManager.load();

        log("&7[5/6] &fРегистрация слушателей...");
        getServer().getPluginManager().registerEvents(new PlayerListener(this), this);

        log("&7[6/6] &fРегистрация команд...");
        CommandHandler handler = new CommandHandler(this);
        getCommand("nr").setExecutor(handler);
        getCommand("nr").setTabCompleter(handler);
        getCommand("login").setExecutor(handler);
        getCommand("login").setTabCompleter(handler);
        getCommand("register").setExecutor(handler);
        getCommand("register").setTabCompleter(handler);

        Bukkit.getScheduler().runTaskTimer(this, () -> authManager.checkTimeouts(), 20L, 20L);

        log("&a✔ &fNReg &aуспешно загружен!");
    }

    @Override
    public void onDisable() {
        if (authManager != null) authManager.saveData();
        if (premiumManager != null) premiumManager.save();
        if (whitelistManager != null) whitelistManager.save();
        log("&c✖ &fNReg &cвыгружен.");
    }

    // ==========================================================
    //  Конфигурации
    // ==========================================================

    public void loadMessages() {
        messagesFile = new File(getDataFolder(), "messages.yml");
        if (!messagesFile.exists()) saveResource("messages.yml", false);
        messagesConfig = YamlConfiguration.loadConfiguration(messagesFile);

        // Старые messages.yml не содержат новых ключей — добавляем, не затирая правки.
        if (!messagesConfig.contains("launcher-login-success")) {
            messagesConfig.set("launcher-login-success", "&aВход через лаунчер выполнен!");
            try {
                messagesConfig.save(messagesFile);
            } catch (Exception ignored) {
            }
        }
    }

    public void reloadAll() {
        reloadConfig();
        loadMessages();
        if (premiumManager != null) premiumManager.reload();
        if (whitelistManager != null) whitelistManager.reload();
    }

    // ==========================================================
    //  Сообщения
    // ==========================================================

    /** Префикс из config.yml (можно менять). */
    public String getPrefix() {
        return getConfig().getString("prefix", "&6[NReg] &r");
    }

    public Component msg(String key) {
        return msgWithPrefix(key);
    }

    public Component msgWithPrefix(String key) {
        String prefix = getPrefix();
        String text = messagesConfig.getString(key, "&c<" + key + ">");
        return deserialize(prefix + text);
    }

    /** Сообщение с префиксом + заменами {key} -> value. */
    public Component msg(String key, String... replacements) {
        String prefix = getPrefix();
        String text = messagesConfig.getString(key, "&c<" + key + ">");
        for (int i = 0; i + 1 < replacements.length; i += 2) {
            text = text.replace(replacements[i], replacements[i + 1]);
        }
        return deserialize(prefix + text);
    }

    /** Сообщение без префикса. */
    public Component rawMsg(String key) {
        return deserialize(messagesConfig.getString(key, "&c<" + key + ">"));
    }

    public static Component color(String s) {
        return deserialize(s);
    }

    public static Component deserialize(String s) {
        if (s == null) s = "";
        return LEGACY.deserialize(s);
    }

    // ==========================================================
    //  Геттеры
    // ==========================================================

    public static NReg getInstance() { return instance; }
    public AuthManager getAuthManager() { return authManager; }
    public PremiumManager getPremiumManager() { return premiumManager; }
    public WhitelistManager getWhitelistManager() { return whitelistManager; }

    // ==========================================================
    //  API для NingSite (смена пароля из лаунчера)
    // ==========================================================

    /** Меняет пароль игрока, даже если он офлайн; сайт перечитывает AuthData.yml. */
    public boolean setPasswordFor(String nick, String newPassword) {
        if (authManager == null) return false;
        boolean ok = authManager.setPassword(nick, newPassword);
        if (ok) SiteBridge.refreshAuthCache();
        return ok;
    }

    /** Есть ли игровой аккаунт (нужно сайту, чтобы выдать пропуск автовхода). */
    public boolean hasAccountFor(String nick) {
        return authManager != null && authManager.hasAccount(nick);
    }

    // ==========================================================
    //  Утилиты
    // ==========================================================

    private void log(String message) {
        Bukkit.getConsoleSender().sendMessage(deserialize(message));
    }
}