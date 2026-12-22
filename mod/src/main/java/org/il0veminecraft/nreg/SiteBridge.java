package org.il0veminecraft.nreg;

/**
 * Мост к NingSite (сайт/лаунчер).
 * <p>
 * В Paper-версии NReg общался с плагином NingSite через Bukkit PluginManager (рефлексия):
 * одноразовые пропуски автовхода и сброс кеша AuthData.yml. В NeoForge Bukkit-плагинов нет,
 * поэтому здесь мост работает как заглушка: автовход из лаунчера просто не срабатывает,
 * а остальные функции NReg работают как обычно.
 */
final class SiteBridge {

    private SiteBridge() {}

    /** Одноразовый пропуск автовхода, выданный сайтом лаунчеру (ник + IP). */
    static boolean consumeGrant(String nick, String ip) {
        return false;
    }

    /** Сообщаем сайту, что пароль изменился и кеш AuthData.yml надо перечитать. */
    static void refreshAuthCache() {
        // В NeoForge-версии внешнего сайта нет — ничего не делаем.
    }
}
