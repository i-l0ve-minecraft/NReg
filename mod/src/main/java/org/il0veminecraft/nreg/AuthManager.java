package org.il0veminecraft.nreg;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

public class AuthManager {

    private final NReg plugin;
    private final Path dataFile;
    private YamlConfig dataConfig = YamlConfig.loadText("");

    private final Map<String, AccountData> accounts = new ConcurrentHashMap<>();
    private final Set<UUID> unauthenticated = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Long> joinTimes = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean> premiumCache = new ConcurrentHashMap<>();

    // Reconnect grace
    private final Map<UUID, Long> graceUntil = new ConcurrentHashMap<>();
    private final Map<UUID, String> graceIp = new ConcurrentHashMap<>();

    public AuthManager(NReg plugin) {
        this.plugin = plugin;
        this.dataFile = plugin.getDataFolder().resolve("AuthData.yml");
    }

    // ==========================================================
    //  Модель данных
    // ==========================================================

    public static class AccountData {
        public volatile String passwordHash;
        public volatile String lastIp;
        public volatile long sessionUntil;

        public AccountData(String passwordHash) {
            this.passwordHash = passwordHash;
        }
    }

    // ==========================================================
    //  Загрузка / сохранение
    // ==========================================================

    public synchronized void loadData() {
        if (!Files.exists(dataFile)) {
            try {
                if (dataFile.getParent() != null) Files.createDirectories(dataFile.getParent());
                Files.createFile(dataFile);
            } catch (IOException e) {
                plugin.getLogger().error("Не удалось создать AuthData.yml: {}", e.getMessage());
            }
        }
        try {
            dataConfig = Files.exists(dataFile) ? YamlConfig.load(dataFile) : YamlConfig.loadText("");
        } catch (IOException e) {
            plugin.getLogger().error("Не удалось загрузить AuthData.yml: {}", e.getMessage());
            dataConfig = YamlConfig.loadText("");
        }
        accounts.clear();

        for (String key : dataConfig.getKeys()) {
            YamlConfig sec = dataConfig.getSection(key);
            if (sec != null) {
                AccountData data = new AccountData(sec.getString("password"));
                data.lastIp = sec.getString("last-ip");
                data.sessionUntil = sec.getLong("session-until", 0L);
                accounts.put(key.toLowerCase(Locale.ROOT), data);
            } else {
                String hash = dataConfig.getString(key);
                if (hash != null) accounts.put(key.toLowerCase(Locale.ROOT), new AccountData(hash));
            }
        }
        plugin.getLogger().info("Загружено {} аккаунтов.", accounts.size());
    }

    public synchronized void saveData() {
        YamlConfig out = YamlConfig.loadText("");
        for (Map.Entry<String, AccountData> e : accounts.entrySet()) {
            String path = e.getKey();
            AccountData d = e.getValue();
            if (d.passwordHash != null) out.set(path + ".password", d.passwordHash);
            if (d.lastIp != null) out.set(path + ".last-ip", d.lastIp);
            if (d.sessionUntil > 0) out.set(path + ".session-until", d.sessionUntil);
        }
        try {
            out.save(dataFile);
            dataConfig = out;
        } catch (IOException e) {
            plugin.getLogger().error("Не удалось сохранить AuthData.yml: {}", e.getMessage());
        }
    }

    // ==========================================================
    //  Регистрация / вход / смена пароля
    // ==========================================================

    public boolean isRegistered(String name) {
        return name != null && accounts.containsKey(name.toLowerCase(Locale.ROOT));
    }

    public boolean isRegistered(ServerPlayer player) {
        return isRegistered(player.getGameProfile().getName());
    }

    public boolean register(ServerPlayer player, String password) {
        String name = player.getGameProfile().getName().toLowerCase(Locale.ROOT);
        if (accounts.containsKey(name)) return false;
        AccountData data = new AccountData(PasswordUtil.hash(password));
        updateSession(player.getGameProfile().getName(), getIp(player), data);
        accounts.put(name, data);
        saveData();
        return true;
    }

    public boolean login(ServerPlayer player, String password) {
        AccountData data = accounts.get(player.getGameProfile().getName().toLowerCase(Locale.ROOT));
        if (data == null) return false;
        boolean ok = PasswordUtil.verify(password, data.passwordHash);
        if (ok) {
            updateSession(player.getGameProfile().getName(), getIp(player), data);
            saveData();
        }
        return ok;
    }

    public boolean changePassword(ServerPlayer player, String current, String newPass) {
        if (!login(player, current)) return false;
        AccountData data = accounts.get(player.getGameProfile().getName().toLowerCase(Locale.ROOT));
        data.passwordHash = PasswordUtil.hash(newPass);
        saveData();
        return true;
    }

    public boolean hasAccount(String name) {
        return name != null && accounts.containsKey(name.toLowerCase(Locale.ROOT));
    }

    /**
     * Смена пароля без входа в игру (из лаунчера/сайта). Создаёт запись, если её ещё нет.
     * Заодно сбрасывает IP-сессию: после смены пароля старый пропуск не должен работать.
     */
    public boolean setPassword(String name, String password) {
        if (name == null || name.isBlank() || password == null || password.isEmpty()) return false;

        String key = name.toLowerCase(Locale.ROOT);
        AccountData data = accounts.get(key);

        if (data == null) {
            data = new AccountData(PasswordUtil.hash(password));
            accounts.put(key, data);
        } else {
            data.passwordHash = PasswordUtil.hash(password);
        }

        data.lastIp = null;
        data.sessionUntil = 0L;
        saveData();

        plugin.getLogger().info("Пароль игрока {} изменён через лаунчер/сайт.", name);
        return true;
    }

    // ==========================================================
    //  Session по IP
    // ==========================================================

    public boolean isSessionEnabled() {
        return plugin.getConfig().getBoolean("session.enabled", true);
    }

    public int getSessionHours() {
        return plugin.getConfig().getInt("session.duration-hours", 24);
    }

    private void updateSession(String name, String ip, AccountData data) {
        if (!isSessionEnabled()) {
            data.sessionUntil = 0L;
            return;
        }
        int hours = getSessionHours();
        if (hours <= 0) {
            data.sessionUntil = 0L;
            return;
        }
        data.lastIp = ip;
        data.sessionUntil = System.currentTimeMillis() + hours * 3600_000L;
    }

    public boolean isSessionValidByData(String name, String ip) {
        if (!isSessionEnabled()) return false;
        AccountData data = accounts.get(name.toLowerCase(Locale.ROOT));
        if (data == null) return false;
        if (data.lastIp == null || data.sessionUntil <= 0) return false;
        if (System.currentTimeMillis() > data.sessionUntil) return false;
        if (ip == null || !ip.equals(data.lastIp)) return false;

        if (plugin.getConfig().getBoolean("session.refresh-on-join", true)) {
            updateSession(name, ip, data);
            saveData();
        }
        return true;
    }

    // ==========================================================
    //  Reconnect Grace Period
    // ==========================================================

    public boolean isGraceGloballyEnabled() {
        if (!plugin.getConfig().getBoolean("reconnect-grace.enabled", true)) return false;
        return getGraceSeconds() > 0;
    }

    public int getGraceSeconds() {
        return plugin.getConfig().getInt("reconnect-grace.seconds", 30);
    }

    public void markGrace(ServerPlayer player) {
        if (!isGraceGloballyEnabled()) return;
        String name = player.getGameProfile().getName();
        if (!plugin.getPremiumManager()
                .isActive(name, PremiumManager.FEATURE_RECONNECT_GRACE)) return;

        long until = System.currentTimeMillis() + getGraceSeconds() * 1000L;
        graceUntil.put(player.getUUID(), until);
        graceIp.put(player.getUUID(), getIp(player));
    }

    private boolean isInGraceByData(String name, UUID uuid, String ip) {
        if (!isGraceGloballyEnabled()) return false;
        if (!plugin.getPremiumManager()
                .isActive(name, PremiumManager.FEATURE_RECONNECT_GRACE)) return false;

        Long until = graceUntil.get(uuid);
        if (until == null) return false;
        if (System.currentTimeMillis() > until) {
            graceUntil.remove(uuid);
            graceIp.remove(uuid);
            return false;
        }
        if (plugin.getConfig().getBoolean("reconnect-grace.require-same-ip", true)) {
            String stored = graceIp.get(uuid);
            if (stored == null || !stored.equals(ip)) return false;
        }
        return true;
    }

    public void clearGrace(UUID uuid) {
        graceUntil.remove(uuid);
        graceIp.remove(uuid);
    }

    // ==========================================================
    //  Состояние аутентификации
    // ==========================================================

    public void setAuthenticated(ServerPlayer player) {
        unauthenticated.remove(player.getUUID());
        joinTimes.remove(player.getUUID());
    }

    public void setUnauthenticated(ServerPlayer player) {
        unauthenticated.add(player.getUUID());
        joinTimes.put(player.getUUID(), System.currentTimeMillis());
    }

    public boolean isAuthenticated(ServerPlayer player) {
        return !unauthenticated.contains(player.getUUID());
    }

    public void clearPlayerState(UUID uuid) {
        unauthenticated.remove(uuid);
        joinTimes.remove(uuid);
    }

    // ==========================================================
    //  Проверки при входе
    // ==========================================================

    /**
     * Синхронные проверки автовхода (без обращения к сети):
     * bypass → grace → session. Если ничего не подошло — null.
     */
    public String checkPreLogin(String name, UUID uuid, String ip) {
        if (isBypassedByData(name, uuid)) return "bypass";
        if (isInGraceByData(name, uuid, ip)) return "grace";
        if (isSessionValidByData(name, ip)) return "session";
        return null;
    }

    // ==========================================================
    //  Bypass
    // ==========================================================

    private boolean isBypassedByData(String name, UUID uuid) {
        List<String> list = plugin.getConfig().getStringList("bypass-auth");
        if (list.isEmpty()) return false;
        String lowerName = name.toLowerCase(Locale.ROOT);
        String uuidStr = uuid.toString().toLowerCase(Locale.ROOT);
        for (String entry : list) {
            if (entry == null || entry.isEmpty()) continue;
            String e = entry.toLowerCase(Locale.ROOT);
            if (e.equals(lowerName) || e.equals(uuidStr)) return true;
        }
        return false;
    }

    public boolean isBypassed(ServerPlayer player) {
        return isBypassedByData(player.getGameProfile().getName(), player.getUUID());
    }

    public List<String> getBypassList() {
        return plugin.getConfig().getStringList("bypass-auth");
    }

    public boolean addBypass(String entry) {
        List<String> list = new ArrayList<>(plugin.getConfig().getStringList("bypass-auth"));
        if (list.stream().anyMatch(s -> s.equalsIgnoreCase(entry))) return false;
        list.add(entry);
        plugin.getConfig().set("bypass-auth", list);
        plugin.saveConfig();
        return true;
    }

    public boolean removeBypass(String entry) {
        List<String> list = new ArrayList<>(plugin.getConfig().getStringList("bypass-auth"));
        boolean removed = list.removeIf(s -> s.equalsIgnoreCase(entry));
        if (removed) {
            plugin.getConfig().set("bypass-auth", list);
            plugin.saveConfig();
        }
        return removed;
    }

    // ==========================================================
    //  Premium (Mojang API)
    // ==========================================================

    /**
     * Пытается автоматически войти как лицензионный игрок.
     * Если результат уже в кеше и он положительный — возвращает "premium" сразу.
     * Если нужно сходить в Mojang API — запускает проверку асинхронно и возвращает null;
     * при успехе игрок будет аутентифицирован по возвращении в главный поток сервера.
     */
    public String tryPremiumAutoLogin(ServerPlayer player) {
        if (!plugin.getConfig().getBoolean("premium-auto-login", true)) return null;
        UUID uuid = player.getUUID();
        if (uuid.version() != 4) return null;

        final boolean useCache = plugin.getConfig().getBoolean("premium-cache", true);
        if (useCache) {
            Boolean cached = premiumCache.get(uuid);
            if (cached != null) return cached ? "premium" : null;
        }

        final MinecraftServer server = player.getServer();
        final String name = player.getGameProfile().getName();
        if (server == null) return null;

        CompletableFuture.runAsync(() -> {
            boolean result = doMojangCheck(uuid, name);
            if (useCache) premiumCache.put(uuid, result);
            if (!result) return;
            server.execute(() -> {
                ServerPlayer online = server.getPlayerList().getPlayer(uuid);
                if (online != null && !isAuthenticated(online)) {
                    setAuthenticated(online);
                    online.sendSystemMessage(plugin.msg("premium-auto-login-success"));
                    plugin.getLogger().info("Игрок {} автоматически вошёл как лицензионный.", name);
                }
            });
        });
        return null;
    }

    private boolean doMojangCheck(UUID uuid, String expectedName) {
        try {
            String uuidNoDash = uuid.toString().replace("-", "");
            int timeout = plugin.getConfig().getInt("premium-api-timeout", 5000);
            HttpURLConnection conn = (HttpURLConnection) URI.create(
                    "https://sessionserver.mojang.com/session/minecraft/profile/" + uuidNoDash
            ).toURL().openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(timeout);
            conn.setReadTimeout(timeout);
            conn.setRequestProperty("User-Agent", "NReg/1.0");
            conn.setRequestProperty("Accept", "application/json");

            int code = conn.getResponseCode();
            if (code != 200) return false;

            try (BufferedReader r = new BufferedReader(new InputStreamReader(conn.getInputStream()))) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
                String json = sb.toString().toLowerCase(Locale.ROOT);
                return json.contains("\"id\"")
                        && json.contains("\"name\":\"" + expectedName.toLowerCase(Locale.ROOT) + "\"");
            }
        } catch (Exception e) {
            plugin.getLogger().warn("[Premium] Ошибка для {}: {}", expectedName, e.getMessage());
            return false;
        }
    }

    public void clearCache(UUID uuid) {
        premiumCache.remove(uuid);
    }

    // ==========================================================
    //  Утилиты
    // ==========================================================

    private String getIp(ServerPlayer player) {
        String ip = player.getIpAddress();
        return ip == null || ip.isEmpty() || ip.equals("<unknown>") ? null : ip;
    }

    // ==========================================================
    //  Таймауты
    // ==========================================================

    public void checkTimeouts(MinecraftServer server) {
        int timeout = plugin.getConfig().getInt("auth-timeout", 60);
        if (timeout <= 0) return;
        long now = System.currentTimeMillis();
        for (UUID uuid : new HashSet<>(unauthenticated)) {
            ServerPlayer p = server.getPlayerList().getPlayer(uuid);
            if (p == null) {
                unauthenticated.remove(uuid);
                joinTimes.remove(uuid);
                continue;
            }
            Long join = joinTimes.get(uuid);
            if (join != null && (now - join) / 1000 >= timeout) {
                p.connection.disconnect(plugin.rawMsg("timeout-kick"));
                unauthenticated.remove(uuid);
                joinTimes.remove(uuid);
            }
        }
    }
}
