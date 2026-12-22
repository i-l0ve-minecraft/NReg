package org.il0veminecraft.nReg;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class AuthManager {

    private final NReg plugin;
    private final File dataFile;
    private FileConfiguration dataConfig;

    private final Map<String, AccountData> accounts = new ConcurrentHashMap<>();
    private final Set<UUID> unauthenticated = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Long> joinTimes = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean> premiumCache = new ConcurrentHashMap<>();

    // Reconnect grace
    private final Map<UUID, Long> graceUntil = new ConcurrentHashMap<>();
    private final Map<UUID, String> graceIp = new ConcurrentHashMap<>();

    // Pre-auth результаты
    private final Map<UUID, String> preAuthReasons = new ConcurrentHashMap<>();

    public AuthManager(NReg plugin) {
        this.plugin = plugin;
        this.dataFile = new File(plugin.getDataFolder(), "AuthData.yml");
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

    public void loadData() {
        if (!dataFile.exists()) {
            try {
                dataFile.getParentFile().mkdirs();
                dataFile.createNewFile();
            } catch (IOException e) {
                plugin.getLogger().severe("Не удалось создать AuthData.yml: " + e.getMessage());
            }
        }
        dataConfig = YamlConfiguration.loadConfiguration(dataFile);
        accounts.clear();

        for (String key : dataConfig.getKeys(false)) {
            ConfigurationSection sec = dataConfig.getConfigurationSection(key);
            if (sec != null) {
                AccountData data = new AccountData(sec.getString("password"));
                data.lastIp = sec.getString("last-ip");
                data.sessionUntil = sec.getLong("session-until", 0L);
                accounts.put(key.toLowerCase(), data);
            } else {
                String hash = dataConfig.getString(key);
                if (hash != null) accounts.put(key.toLowerCase(), new AccountData(hash));
            }
        }
        plugin.getLogger().info("Загружено " + accounts.size() + " аккаунтов.");
    }

    public void saveData() {
        for (String key : new HashSet<>(dataConfig.getKeys(false))) {
            dataConfig.set(key, null);
        }
        for (Map.Entry<String, AccountData> e : accounts.entrySet()) {
            String path = e.getKey();
            AccountData d = e.getValue();
            dataConfig.set(path + ".password", d.passwordHash);
            if (d.lastIp != null) dataConfig.set(path + ".last-ip", d.lastIp);
            if (d.sessionUntil > 0) dataConfig.set(path + ".session-until", d.sessionUntil);
        }
        try {
            dataConfig.save(dataFile);
        } catch (IOException e) {
            plugin.getLogger().severe("Не удалось сохранить AuthData.yml: " + e.getMessage());
        }
    }

    // ==========================================================
    //  Регистрация / вход / смена пароля
    // ==========================================================

    public boolean isRegistered(Player player) {
        return accounts.containsKey(player.getName().toLowerCase());
    }

    public boolean register(Player player, String password) {
        String name = player.getName().toLowerCase();
        if (accounts.containsKey(name)) return false;
        AccountData data = new AccountData(PasswordUtil.hash(password));
        updateSession(player.getName(), getIp(player), data);
        accounts.put(name, data);
        saveData();
        return true;
    }

    public boolean login(Player player, String password) {
        AccountData data = accounts.get(player.getName().toLowerCase());
        if (data == null) return false;
        boolean ok = PasswordUtil.verify(password, data.passwordHash);
        if (ok) {
            updateSession(player.getName(), getIp(player), data);
            saveData();
        }
        return ok;
    }

    public boolean changePassword(Player player, String current, String newPass) {
        if (!login(player, current)) return false;
        AccountData data = accounts.get(player.getName().toLowerCase());
        data.passwordHash = PasswordUtil.hash(newPass);
        saveData();
        return true;
    }

    public boolean hasAccount(String name) {
        return name != null && accounts.containsKey(name.toLowerCase());
    }

    /**
     * Смена пароля без входа в игру (из лаунчера/сайта). Создаёт запись, если её ещё нет.
     * Заодно сбрасывает IP-сессию: после смены пароля старый пропуск не должен работать.
     */
    public boolean setPassword(String name, String password) {
        if (name == null || name.isBlank() || password == null || password.isEmpty()) return false;

        String key = name.toLowerCase();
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

        plugin.getLogger().info("Пароль игрока " + name + " изменён через лаунчер/сайт.");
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
        AccountData data = accounts.get(name.toLowerCase());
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

    public void markGrace(Player player) {
        if (!isGraceGloballyEnabled()) return;
        if (!plugin.getPremiumManager()
                .isActive(player.getName(), PremiumManager.FEATURE_RECONNECT_GRACE)) return;

        long until = System.currentTimeMillis() + getGraceSeconds() * 1000L;
        graceUntil.put(player.getUniqueId(), until);
        graceIp.put(player.getUniqueId(), getIp(player));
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

    public void setAuthenticated(Player player) {
        unauthenticated.remove(player.getUniqueId());
        joinTimes.remove(player.getUniqueId());
    }

    public void setUnauthenticated(Player player) {
        unauthenticated.add(player.getUniqueId());
        joinTimes.put(player.getUniqueId(), System.currentTimeMillis());
    }

    public boolean isAuthenticated(Player player) {
        return !unauthenticated.contains(player.getUniqueId());
    }

    // ==========================================================
    //  PRE-LOGIN
    // ==========================================================

    public String checkPreLogin(String name, UUID uuid, String ip) {
        if (isBypassedByData(name, uuid)) return "bypass";
        if (isInGraceByData(name, uuid, ip)) return "grace";
        if (isSessionValidByData(name, ip)) return "session";

        if (plugin.getConfig().getBoolean("premium-auto-login", true)) {
            if (uuid.version() == 4 && checkMojangProfile(uuid, name)) {
                return "premium";
            }
        }
        return null;
    }

    public void markPreAuth(UUID uuid, String reason) {
        preAuthReasons.put(uuid, reason);
    }

    public String consumePreAuth(UUID uuid) {
        return preAuthReasons.remove(uuid);
    }

    public void clearPreAuth(UUID uuid) {
        preAuthReasons.remove(uuid);
    }

    // ==========================================================
    //  Bypass
    // ==========================================================

    private boolean isBypassedByData(String name, UUID uuid) {
        List<String> list = plugin.getConfig().getStringList("bypass-auth");
        if (list.isEmpty()) return false;
        String lowerName = name.toLowerCase();
        String uuidStr = uuid.toString().toLowerCase();
        for (String entry : list) {
            if (entry == null || entry.isEmpty()) continue;
            String e = entry.toLowerCase();
            if (e.equals(lowerName) || e.equals(uuidStr)) return true;
        }
        return false;
    }

    public boolean isBypassed(Player player) {
        return isBypassedByData(player.getName(), player.getUniqueId());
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

    private boolean checkMojangProfile(UUID uuid, String expectedName) {
        if (plugin.getConfig().getBoolean("premium-cache", true)) {
            Boolean cached = premiumCache.get(uuid);
            if (cached != null) return cached;
        }
        boolean result = doMojangCheck(uuid, expectedName);
        if (plugin.getConfig().getBoolean("premium-cache", true)) {
            premiumCache.put(uuid, result);
        }
        return result;
    }

    private boolean doMojangCheck(UUID uuid, String expectedName) {
        try {
            String uuidNoDash = uuid.toString().replace("-", "");
            URL url = new URL("https://sessionserver.mojang.com/session/minecraft/profile/" + uuidNoDash);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(plugin.getConfig().getInt("premium-api-timeout", 5000));
            conn.setReadTimeout(plugin.getConfig().getInt("premium-api-timeout", 5000));
            conn.setRequestProperty("User-Agent", "NReg/1.0");
            conn.setRequestProperty("Accept", "application/json");

            int code = conn.getResponseCode();
            if (code != 200) return false;

            try (BufferedReader r = new BufferedReader(new InputStreamReader(conn.getInputStream()))) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
                String json = sb.toString().toLowerCase();
                return json.contains("\"id\"")
                        && json.contains("\"name\":\"" + expectedName.toLowerCase() + "\"");
            }
        } catch (Exception e) {
            plugin.getLogger().warning("[Premium] Ошибка для " + expectedName + ": " + e.getMessage());
            return false;
        }
    }

    public void clearCache(UUID uuid) {
        premiumCache.remove(uuid);
    }

    // ==========================================================
    //  Утилиты
    // ==========================================================

    private String getIp(Player player) {
        return player.getAddress() != null && player.getAddress().getAddress() != null
                ? player.getAddress().getAddress().getHostAddress()
                : null;
    }

    // ==========================================================
    //  Таймауты
    // ==========================================================

    public void checkTimeouts() {
        int timeout = plugin.getConfig().getInt("auth-timeout", 60);
        if (timeout <= 0) return;
        long now = System.currentTimeMillis();
        for (UUID uuid : new HashSet<>(unauthenticated)) {
            Player p = plugin.getServer().getPlayer(uuid);
            if (p == null) {
                unauthenticated.remove(uuid);
                joinTimes.remove(uuid);
                continue;
            }
            Long join = joinTimes.get(uuid);
            if (join != null && (now - join) / 1000 >= timeout) {
                p.kick(plugin.rawMsg("timeout-kick"));
                unauthenticated.remove(uuid);
                joinTimes.remove(uuid);
            }
        }
    }
}