package org.il0veminecraft.nReg;

import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;

/**
 * Мост к NingSite (оба плагина работают на одном сервере).
 * Нужен, чтобы не тянуть зависимость NReg → NingSite и работать, даже если сайта нет.
 */
final class SiteBridge {

    private SiteBridge() {}

    private static Object invoke(String method, Class<?>[] types, Object... args) {
        try {
            Plugin site = Bukkit.getPluginManager().getPlugin("NingSite");
            if (site == null) return null;
            Method m = site.getClass().getMethod(method, types);
            return m.invoke(site, args);
        } catch (Throwable t) {
            NReg self = NReg.getInstance();
            if (self != null) self.getLogger().warning("[NReg] NingSite." + method + ": " + t.getMessage());
            else Bukkit.getLogger().warning("[NReg] NingSite." + method + ": " + t.getMessage());
            return null;
        }
    }

    /** Одноразовый пропуск автовхода, выданный сайту лаунчером (ник + IP). */
    static boolean consumeGrant(String nick, String ip) {
        return Boolean.TRUE.equals(invoke("consumeGameGrant",
                new Class<?>[]{String.class, String.class}, nick, ip));
    }

    /** Сообщаем сайту, что пароль изменился и кеш AuthData.yml надо перечитать. */
    static void refreshAuthCache() {
        invoke("refreshAuthCache", new Class<?>[]{});
    }
}
