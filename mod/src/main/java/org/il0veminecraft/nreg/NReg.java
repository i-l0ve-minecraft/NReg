package org.il0veminecraft.nreg;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * NReg для NeoForge 1.21.1 — серверный мод регистрации и входа игроков.
 * Порт Paper-плагина NReg 2.3.0: /register, /login, сессии по IP, reconnect-grace,
 * whitelist, bypass-список и авто-вход лицензионных игроков.
 */
@Mod(NReg.MODID)
public final class NReg {

    public static final String MODID = "nreg";
    /**
     * Папка конфигурации: {@code config/NReg}. Совпадает с путём, который NingSite
     * по умолчанию читает для входа/регистрации ({@code auth.file: "NReg/AuthData.yml"}
     * относительно папки config), и с именем папки старого Paper-плагина.
     */
    public static final String DATA_FOLDER = "NReg";
    public static final Logger LOGGER = LoggerFactory.getLogger("NReg");

    private static NReg instance;

    private Path dataFolder;
    private YamlConfig config = YamlConfig.loadText("");
    private YamlConfig messagesConfig = YamlConfig.loadText("");
    private AuthManager authManager;
    private PremiumManager premiumManager;
    private WhitelistManager whitelistManager;
    private PlayerListener listener;
    private MinecraftServer server;
    private int tickCounter;

    public NReg(IEventBus modBus, ModContainer container) {
        instance = this;
        NeoForge.EVENT_BUS.addListener(this::onRegisterCommands);
        NeoForge.EVENT_BUS.addListener(Perms::register);
        NeoForge.EVENT_BUS.addListener(this::onServerAboutToStart);
        NeoForge.EVENT_BUS.addListener(this::onServerStopping);
        NeoForge.EVENT_BUS.addListener(this::onServerTick);
    }

    // ==========================================================
    //  Жизненный цикл сервера (аналог onEnable / onDisable)
    // ==========================================================

    private void onServerAboutToStart(ServerAboutToStartEvent event) {
        this.server = event.getServer();
        this.dataFolder = resolveDataFolder();
        try {
            Files.createDirectories(dataFolder);
        } catch (IOException e) {
            LOGGER.error("Не удалось создать папку конфигурации {}: {}", dataFolder, e.getMessage());
        }

        log("&e╔══════════════════════════════════╗");
        log("&e║      &6NReg &7– &aЗагрузка           &e║");
        log("&e╚══════════════════════════════════╝");

        log("&7[1/6] &fЗагрузка конфигураций...");
        saveResource("config.yml", false);
        saveResource("messages.yml", false);
        saveResource("premusers.yml", false);
        saveResource("whitelist.yml", false);
        loadConfig();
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
        listener = new PlayerListener(this);
        NeoForge.EVENT_BUS.register(listener);

        log("&7[6/6] &fРегистрация команд...");
        // Команды регистрируются в onRegisterCommands (RegisterCommandsEvent).

        log("&a✔ &fNReg &aуспешно загружен!");
    }

    /**
     * Папка данных мода — {@code config/NReg}.
     * Если рядом осталась папка {@code config/nreg} от NReg 1.0.x (на Linux это разные
     * каталоги), переносим её содержимое в {@code config/NReg}, чтобы интеграция с NingSite
     * продолжила работать без ручного переноса AuthData.yml.
     */
    private Path resolveDataFolder() {
        Path base = FMLPaths.CONFIGDIR.get();
        Path dir = base.resolve(DATA_FOLDER);
        Path legacy = base.resolve(MODID);
        try {
            if (!Files.exists(dir) && Files.exists(legacy)) {
                Files.move(legacy, dir);
                LOGGER.info("Папка конфигурации перенесена: {} -> {}", legacy.getFileName(), dir.getFileName());
            }
        } catch (IOException e) {
            LOGGER.warn("Не удалось перенести {} в {}: {}", legacy, dir, e.getMessage());
            if (Files.exists(legacy) && !Files.exists(dir)) dir = legacy;
        }
        return dir;
    }

    private void onServerStopping(ServerStoppingEvent event) {
        if (listener != null) {
            NeoForge.EVENT_BUS.unregister(listener);
            listener = null;
        }
        if (authManager != null) authManager.saveData();
        // premusers.yml и whitelist.yml сохраняются сразу при каждом изменении,
        // поэтому при остановке их не перезаписываем (чтобы не терять комментарии).
        log("&c✖ &fNReg &cвыгружен.");
    }

    private void onRegisterCommands(RegisterCommandsEvent event) {
        CommandHandler.register(event.getDispatcher());
    }

    private void onServerTick(ServerTickEvent.Post event) {
        if (server == null || authManager == null) return;
        if (++tickCounter % 20 == 0) {
            try {
                authManager.checkTimeouts(server);
            } catch (Throwable t) {
                LOGGER.warn("Ошибка проверки таймаутов: {}", t.getMessage());
            }
        }
    }

    // ==========================================================
    //  Конфигурации
    // ==========================================================

    public void loadConfig() {
        Path file = dataFolder.resolve("config.yml");
        if (!Files.exists(file)) saveResource("config.yml", false);
        try {
            config = Files.exists(file) ? YamlConfig.load(file) : YamlConfig.loadText("");
        } catch (IOException e) {
            LOGGER.error("Не удалось загрузить config.yml: {}", e.getMessage());
            config = YamlConfig.loadText("");
        }
    }

    public void saveConfig() {
        try {
            config.save(dataFolder.resolve("config.yml"));
        } catch (IOException e) {
            LOGGER.error("Не удалось сохранить config.yml: {}", e.getMessage());
        }
    }

    public void loadMessages() {
        Path file = dataFolder.resolve("messages.yml");
        if (!Files.exists(file)) saveResource("messages.yml", false);
        try {
            messagesConfig = Files.exists(file) ? YamlConfig.load(file) : YamlConfig.loadText("");
        } catch (IOException e) {
            LOGGER.error("Не удалось загрузить messages.yml: {}", e.getMessage());
            messagesConfig = YamlConfig.loadText("");
        }

        // Старые messages.yml не содержат новых ключей — добавляем, не затирая правки.
        if (!messagesConfig.contains("launcher-login-success")) {
            messagesConfig.set("launcher-login-success", "&aВход через лаунчер выполнен!");
            try {
                messagesConfig.save(file);
            } catch (IOException ignored) {
            }
        }
    }

    public void reloadAll() {
        loadConfig();
        loadMessages();
        if (premiumManager != null) premiumManager.reload();
        if (whitelistManager != null) whitelistManager.reload();
    }

    /** Копирует встроенный ресурс из jar в папку конфигурации (аналог Bukkit saveResource). */
    public void saveResource(String name, boolean overwrite) {
        Path dest = dataFolder.resolve(name);
        if (Files.exists(dest) && !overwrite) return;
        try (InputStream in = NReg.class.getResourceAsStream("/" + MODID + "/" + name)) {
            if (in == null) {
                LOGGER.warn("Встроенный ресурс не найден: {}", name);
                return;
            }
            if (dest.getParent() != null) Files.createDirectories(dest.getParent());
            Files.copy(in, dest, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            LOGGER.error("Не удалось скопировать ресурс {}: {}", name, e.getMessage());
        }
    }

    // ==========================================================
    //  Сообщения
    // ==========================================================

    /** Префикс из config.yml (можно менять). */
    public String getPrefix() {
        return config.getString("prefix", "&6[NReg] &r");
    }

    public Component msg(String key) {
        return msgWithPrefix(key);
    }

    public Component msgWithPrefix(String key) {
        String prefix = getPrefix();
        String text = messagesConfig.getString(key, "&c<" + key + ">");
        return Text.parse(prefix + text);
    }

    /** Сообщение с префиксом + заменами {key} -> value. */
    public Component msg(String key, String... replacements) {
        String prefix = getPrefix();
        String text = messagesConfig.getString(key, "&c<" + key + ">");
        for (int i = 0; i + 1 < replacements.length; i += 2) {
            text = text.replace(replacements[i], replacements[i + 1]);
        }
        return Text.parse(prefix + text);
    }

    /** Сообщение без префикса. */
    public Component rawMsg(String key) {
        return Text.parse(messagesConfig.getString(key, "&c<" + key + ">"));
    }

    public static Component color(String s) {
        return Text.parse(s);
    }

    // ==========================================================
    //  Геттеры
    // ==========================================================

    public static NReg getInstance() { return instance; }
    public AuthManager getAuthManager() { return authManager; }
    public PremiumManager getPremiumManager() { return premiumManager; }
    public WhitelistManager getWhitelistManager() { return whitelistManager; }
    public YamlConfig getConfig() { return config; }
    public Path getDataFolder() { return dataFolder; }
    public MinecraftServer getServer() { return server; }
    public Logger getLogger() { return LOGGER; }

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
        LOGGER.info(Text.strip(message));
    }
}
