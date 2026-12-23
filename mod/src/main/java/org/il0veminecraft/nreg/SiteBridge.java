package org.il0veminecraft.nreg;

/**
 * Мост к моду NingSite (NeoForge, modId {@code ningsite}).
 * <p>
 * В Paper-версии NReg общался с плагином NingSite через Bukkit PluginManager.
 * В NeoForge оба мода серверные, поэтому интеграция сделана без жёсткой зависимости:
 * через рефлексию по контракту класса {@code org.il0veminecraft.ningSite.NingSite}.
 * Если мод NingSite не установлен или его API отличается — методы просто возвращают
 * false / ничего не делают, остальные функции NReg работают как обычно.
 * <p>
 * Контракт (NingSite 8.0.0+):
 * <ul>
 *   <li>{@code public static NingSite NingSite.get()}</li>
 *   <li>{@code public boolean NingSite.consumeGameGrant(String nick, String ip)}</li>
 *   <li>{@code public boolean NingSite.refreshAuthCache()}</li>
 * </ul>
 */
final class SiteBridge {

    /** Реальный класс мода NingSite (пакет с заглавной S: ningSite). */
    private static final String SITE_CLASS = "org.il0veminecraft.ningSite.NingSite";

    private SiteBridge() {}

    /** Экземпляр мода NingSite или null, если он не установлен. */
    private static Object site() {
        try {
            Class<?> cls = Class.forName(SITE_CLASS);
            return cls.getMethod("get").invoke(null);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Установлен ли мод NingSite (для /nr debug). */
    static boolean isAvailable() {
        return site() != null;
    }

    /** Одноразовый пропуск автовхода, выданный сайтом лаунчеру (ник + IP). */
    static boolean consumeGrant(String nick, String ip) {
        Object site = site();
        if (site == null) return false;
        try {
            Object res = site.getClass()
                    .getMethod("consumeGameGrant", String.class, String.class)
                    .invoke(site, nick, ip);
            return Boolean.TRUE.equals(res);
        } catch (Throwable t) {
            NReg plugin = NReg.getInstance();
            if (plugin != null) plugin.getLogger().warn("[NReg] NingSite.consumeGameGrant: {}", t.getMessage());
            return false;
        }
    }

    /** Сообщаем сайту, что пароль изменился и кеш AuthData.yml надо перечитать. */
    static void refreshAuthCache() {
        Object site = site();
        if (site == null) return;
        try {
            site.getClass().getMethod("refreshAuthCache").invoke(site);
        } catch (Throwable t) {
            NReg plugin = NReg.getInstance();
            if (plugin != null) plugin.getLogger().warn("[NReg] NingSite.refreshAuthCache: {}", t.getMessage());
        }
    }
}
