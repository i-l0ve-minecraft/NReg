package org.il0veminecraft.nReg;

import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public class CommandHandler implements CommandExecutor, TabCompleter {

    private final NReg plugin;
    private final AuthManager auth;

    public CommandHandler(NReg plugin) {
        this.plugin = plugin;
        this.auth = plugin.getAuthManager();
    }

    // ==========================================================
    //  EXECUTE
    // ==========================================================

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        String name = cmd.getName().toLowerCase();

        if (name.equals("nr")) {
            if (args.length == 0) {
                if (sender instanceof Player p) handleFeatureList(p);
                else sendHelp(sender);
                return true;
            }

            String sub = args[0].toLowerCase();

            switch (sub) {
                case "help", "?" -> { sendHelp(sender); return true; }
                case "reload" -> { return handleReload(sender); }
                case "cp", "changepassword" -> { return handleChangePassword(sender, args); }
                case "bypass" -> { return handleBypass(sender, args); }
                case "session" -> { return handleSession(sender, args); }
                case "grace" -> { return handleGrace(sender, args); }
                case "whitelist", "wl" -> { return handleWhitelist(sender, args); }
                case "debug" -> { return handleDebug(sender); }
            }

            String feature = PremiumManager.resolveFeature(sub);
            if (feature != null) return handleFeatureToggle(sender, feature, args);

            sender.sendMessage(plugin.msg("unknown-command"));
            return true;
        }

        if (name.equals("login") || name.equals("l") || name.equals("log")) {
            if (!(sender instanceof Player p)) { sender.sendMessage(plugin.msg("player-only")); return true; }
            if (auth.isAuthenticated(p)) { p.sendMessage(plugin.msg("login-already")); return true; }
            if (args.length < 1) { p.sendMessage(NReg.color("&cИспользование: /login <пароль>")); return true; }
            if (!auth.isRegistered(p)) { p.sendMessage(plugin.msg("register-prompt")); return true; }

            if (auth.login(p, args[0])) {
                auth.setAuthenticated(p);
                p.sendMessage(plugin.msg("login-success"));
                resetMovementSpeed(p);
            } else {
                p.sendMessage(plugin.msg("login-wrong-password"));
            }
            return true;
        }

        if (name.equals("register") || name.equals("r") || name.equals("reg")) {
            if (!(sender instanceof Player p)) { sender.sendMessage(plugin.msg("player-only")); return true; }
            if (auth.isAuthenticated(p) || auth.isRegistered(p)) { p.sendMessage(plugin.msg("register-already")); return true; }
            if (args.length < 2) { p.sendMessage(NReg.color("&cИспользование: /register <пароль> <подтверждение>")); return true; }
            if (args[0].length() < 4) { p.sendMessage(plugin.msg("register-password-too-short")); return true; }
            if (!args[0].equals(args[1])) { p.sendMessage(plugin.msg("register-password-mismatch")); return true; }

            if (auth.register(p, args[0])) {
                auth.setAuthenticated(p);
                p.sendMessage(plugin.msg("register-success"));
                SiteBridge.refreshAuthCache();
                resetMovementSpeed(p);
            } else {
                p.sendMessage(plugin.msg("register-error"));
            }
            return true;
        }

        return false;
    }

    // ==========================================================
    //  🔓 СБРОС СКОРОСТИ ДВИЖЕНИЯ
    // ==========================================================

    private void resetMovementSpeed(Player p) {
        try {
            AttributeInstance attr = p.getAttribute(
                    Registry.ATTRIBUTE.get(NamespacedKey.minecraft("movement_speed"))
            );
            if (attr != null) attr.setBaseValue(0.1);
        } catch (Throwable ignored) {}

        try {
            p.setWalkSpeed(0.2f);
            p.setFlySpeed(0.1f);
        } catch (Throwable ignored) {}

        try {
            Bukkit.dispatchCommand(
                    Bukkit.getConsoleSender(),
                    "execute as " + p.getName()
                            + " run attribute @s minecraft:movement_speed base set 0.1"
            );
        } catch (Throwable ignored) {}
    }

    // ==========================================================
    //  /nr help
    // ==========================================================

    private void sendHelp(CommandSender sender) {
        boolean admin = sender.hasPermission("nreg.admin");
        boolean player = sender instanceof Player;

        sender.sendMessage(NReg.color("&6&l═══ NReg – Команды ═══"));
        sender.sendMessage(NReg.color("&6Основное:"));
        if (player) {
            sender.sendMessage(NReg.color(" &e/login &7<пароль> &f– войти"));
            sender.sendMessage(NReg.color(" &e/register &7<пароль> <пароль> &f– зарегистрироваться"));
            sender.sendMessage(NReg.color(" &e/nr cp &7<текущий> <новый> &f– сменить пароль"));
        }
        sender.sendMessage(NReg.color(" &e/nr &f– список ваших премиум-функций"));
        sender.sendMessage(NReg.color(" &e/nr grace &7[enable|disable] &f– управление grace"));

        if (admin) {
            sender.sendMessage(NReg.color("&6Админ:"));
            sender.sendMessage(NReg.color(" &e/nr reload &f– перезагрузить конфиги"));
            sender.sendMessage(NReg.color(" &e/nr bypass &7<add|remove|list> [ник] &f– bypass-список"));
            sender.sendMessage(NReg.color(" &e/nr session &7[on|off|time <ч>] &f– сессия по IP"));
            sender.sendMessage(NReg.color(" &e/nr grace &7[on|off|time <сек>] &f– grace глобально"));
            sender.sendMessage(NReg.color(" &e/nr grace access &7<ник> <on|off> &f– выдать доступ"));
            sender.sendMessage(NReg.color(" &e/nr whitelist &7<on|off|add|remove|list> [ник] &f– whitelist"));
            sender.sendMessage(NReg.color(" &e/nr debug &f– диагностика"));
        }
    }

    // ==========================================================
    //  /nr whitelist
    // ==========================================================

    private boolean handleWhitelist(CommandSender sender, String[] args) {
        if (!sender.hasPermission("nreg.admin")) { sender.sendMessage(plugin.msg("admin-only")); return true; }
        WhitelistManager wl = plugin.getWhitelistManager();

        // Статус
        if (args.length == 1) {
            sender.sendMessage(plugin.msg("whitelist-status-header"));
            sender.sendMessage(plugin.msg("whitelist-status-global",
                    "{state}", state(wl.isEnabled())));
            sender.sendMessage(plugin.msg("whitelist-status-count",
                    "{count}", String.valueOf(wl.size())));
            return true;
        }

        switch (args[1].toLowerCase()) {
            case "on" -> {
                wl.setEnabled(true);
                sender.sendMessage(plugin.msg("whitelist-toggled-on"));
            }
            case "off" -> {
                wl.setEnabled(false);
                sender.sendMessage(plugin.msg("whitelist-toggled-off"));
            }
            case "list" -> {
                List<String> list = wl.getPlayers();
                if (list.isEmpty()) {
                    sender.sendMessage(plugin.msg("whitelist-empty"));
                } else {
                    sender.sendMessage(plugin.msg("whitelist-list-header",
                            "{count}", String.valueOf(list.size())));
                    for (String s : list) {
                        sender.sendMessage(plugin.msg("whitelist-list-entry", "{player}", s));
                    }
                }
            }
            case "add" -> {
                if (args.length < 3) { sender.sendMessage(plugin.msg("whitelist-usage")); return true; }
                if (wl.add(args[2])) sender.sendMessage(plugin.msg("whitelist-added", "{player}", args[2]));
                else sender.sendMessage(plugin.msg("whitelist-already", "{player}", args[2]));
            }
            case "remove", "del", "delete" -> {
                if (args.length < 3) { sender.sendMessage(plugin.msg("whitelist-usage")); return true; }
                if (wl.remove(args[2])) sender.sendMessage(plugin.msg("whitelist-removed", "{player}", args[2]));
                else sender.sendMessage(plugin.msg("whitelist-not-found", "{player}", args[2]));
            }
            default -> sender.sendMessage(plugin.msg("whitelist-usage"));
        }
        return true;
    }

    // ==========================================================
    //  /nr debug
    // ==========================================================

    private boolean handleDebug(CommandSender sender) {
        if (!sender.hasPermission("nreg.admin")) { sender.sendMessage(plugin.msg("admin-only")); return true; }
        WhitelistManager wl = plugin.getWhitelistManager();
        sender.sendMessage(NReg.color("&6&l═══ NReg Diagnostics ═══"));
        sender.sendMessage(NReg.color("&7Bypass-список: &f" + auth.getBypassList().size()));
        sender.sendMessage(NReg.color("&7Session: &f" + (auth.isSessionEnabled() ? "вкл" : "выкл")
                + " &7(" + auth.getSessionHours() + " ч.)"));
        sender.sendMessage(NReg.color("&7Grace: &f" + (auth.isGraceGloballyEnabled() ? "вкл" : "выкл")
                + " &7(" + auth.getGraceSeconds() + " сек.)"));
        sender.sendMessage(NReg.color("&7Whitelist: &f" + (wl.isEnabled() ? "вкл" : "выкл")
                + " &7(" + wl.size() + " игроков)"));
        if (sender instanceof Player p) {
            sender.sendMessage(NReg.color("&7Ваш статус: &f"
                    + (auth.isAuthenticated(p) ? "&aаутентифицирован" : "&cне аутентифицирован")));
        }
        return true;
    }

    // ==========================================================
    //  /nr reload
    // ==========================================================

    private boolean handleReload(CommandSender sender) {
        if (!sender.hasPermission("nreg.admin")) { sender.sendMessage(plugin.msg("no-permission")); return true; }
        plugin.reloadAll();
        sender.sendMessage(plugin.msg("reload-success"));
        return true;
    }

    // ==========================================================
    //  /nr cp
    // ==========================================================

    private boolean handleChangePassword(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) { sender.sendMessage(plugin.msg("player-only")); return true; }
        if (args.length < 3) { p.sendMessage(plugin.msg("changepassword-usage")); return true; }
        if (!auth.isAuthenticated(p)) { p.sendMessage(plugin.msg("must-login-first")); return true; }
        if (auth.changePassword(p, args[1], args[2])) {
            p.sendMessage(plugin.msg("changepassword-success"));
            SiteBridge.refreshAuthCache();
        } else {
            p.sendMessage(plugin.msg("changepassword-wrong-current"));
        }
        return true;
    }

    // ==========================================================
    //  /nr bypass
    // ==========================================================

    private boolean handleBypass(CommandSender sender, String[] args) {
        if (!sender.hasPermission("nreg.admin")) { sender.sendMessage(plugin.msg("no-permission")); return true; }
        if (args.length < 2) { sender.sendMessage(NReg.color("&6NReg &7– &f/nr bypass <add|remove|list> [ник]")); return true; }
        switch (args[1].toLowerCase()) {
            case "list" -> {
                var list = auth.getBypassList();
                if (list.isEmpty()) sender.sendMessage(NReg.color("&eСписок bypass пуст."));
                else {
                    sender.sendMessage(NReg.color("&6Bypass-список &7(" + list.size() + "):"));
                    for (String s : list) sender.sendMessage(NReg.color(" &7- &f" + s));
                }
            }
            case "add" -> {
                if (args.length < 3) { sender.sendMessage(NReg.color("&cИспользование: /nr bypass add <ник|UUID>")); return true; }
                if (auth.addBypass(args[2])) sender.sendMessage(NReg.color("&aДобавлен: &f" + args[2]));
                else sender.sendMessage(NReg.color("&cУже в списке: &f" + args[2]));
            }
            case "remove", "del", "delete" -> {
                if (args.length < 3) { sender.sendMessage(NReg.color("&cИспользование: /nr bypass remove <ник|UUID>")); return true; }
                if (auth.removeBypass(args[2])) sender.sendMessage(NReg.color("&aУдалён: &f" + args[2]));
                else sender.sendMessage(NReg.color("&cНе найден: &f" + args[2]));
            }
            default -> sender.sendMessage(NReg.color("&cИспользуйте add|remove|list."));
        }
        return true;
    }

    // ==========================================================
    //  /nr session
    // ==========================================================

    private boolean handleSession(CommandSender sender, String[] args) {
        if (!sender.hasPermission("nreg.admin")) { sender.sendMessage(plugin.msg("admin-only")); return true; }

        if (args.length == 1) {
            sender.sendMessage(plugin.msg("session-status-header"));
            sender.sendMessage(plugin.msg("session-status-global", "{state}",
                    state(plugin.getConfig().getBoolean("session.enabled", true))));
            sender.sendMessage(plugin.msg("session-status-time", "{hours}",
                    String.valueOf(auth.getSessionHours())));
            sender.sendMessage(plugin.msg("session-status-refresh", "{state}",
                    state(plugin.getConfig().getBoolean("session.refresh-on-join", true))));
            return true;
        }

        switch (args[1].toLowerCase()) {
            case "on" -> {
                plugin.getConfig().set("session.enabled", true);
                plugin.saveConfig();
                sender.sendMessage(plugin.msg("session-toggled-on"));
            }
            case "off" -> {
                plugin.getConfig().set("session.enabled", false);
                plugin.saveConfig();
                sender.sendMessage(plugin.msg("session-toggled-off"));
            }
            case "time" -> {
                if (args.length < 3) { sender.sendMessage(plugin.msg("session-usage")); return true; }
                try {
                    int hours = Integer.parseInt(args[2]);
                    if (hours < 0) throw new NumberFormatException();
                    plugin.getConfig().set("session.duration-hours", hours);
                    plugin.saveConfig();
                    sender.sendMessage(plugin.msg("session-time-set", "{hours}", String.valueOf(hours)));
                } catch (NumberFormatException e) {
                    sender.sendMessage(NReg.color("&cЧисло часов должно быть ≥ 0."));
                }
            }
            default -> sender.sendMessage(plugin.msg("session-usage"));
        }
        return true;
    }

    // ==========================================================
    //  /nr grace
    // ==========================================================

    private boolean handleGrace(CommandSender sender, String[] args) {
        PremiumManager pm = plugin.getPremiumManager();

        if (args.length == 1) {
            sender.sendMessage(plugin.msg("grace-status-header"));
            sender.sendMessage(plugin.msg("grace-status-global", "{state}",
                    state(plugin.getConfig().getBoolean("reconnect-grace.enabled", true))));
            sender.sendMessage(plugin.msg("grace-status-time", "{seconds}",
                    String.valueOf(auth.getGraceSeconds())));
            if (sender instanceof Player p) {
                if (!pm.hasAccess(p.getName(), PremiumManager.FEATURE_RECONNECT_GRACE)) {
                    p.sendMessage(NReg.color(" &7- У вас: &7нет доступа"));
                } else {
                    boolean on = pm.isEnabled(p.getName(), PremiumManager.FEATURE_RECONNECT_GRACE);
                    p.sendMessage(NReg.color(" &7- У вас: " + (on ? "&aвключено" : "&cвыключено")));
                }
            }
            return true;
        }

        String action = args[1].toLowerCase();

        if (action.equals("enable") || action.equals("disable")) {
            if (!(sender instanceof Player p)) { sender.sendMessage(plugin.msg("player-only")); return true; }
            if (!pm.hasAccess(p.getName(), PremiumManager.FEATURE_RECONNECT_GRACE)) {
                p.sendMessage(plugin.msg("premium-no-access"));
                return true;
            }
            boolean value = action.equals("enable");
            pm.setEnabled(p.getName(), PremiumManager.FEATURE_RECONNECT_GRACE, value);
            p.sendMessage(plugin.msg(value ? "premium-enabled" : "premium-disabled",
                    "{feature}", PremiumManager.FEATURE_RECONNECT_GRACE));
            return true;
        }

        if (!sender.hasPermission("nreg.admin")) { sender.sendMessage(plugin.msg("admin-only")); return true; }

        switch (action) {
            case "on" -> {
                plugin.getConfig().set("reconnect-grace.enabled", true);
                plugin.saveConfig();
                sender.sendMessage(plugin.msg("grace-toggled-on"));
            }
            case "off" -> {
                plugin.getConfig().set("reconnect-grace.enabled", false);
                plugin.saveConfig();
                sender.sendMessage(plugin.msg("grace-toggled-off"));
            }
            case "time" -> {
                if (args.length < 3) { sender.sendMessage(plugin.msg("grace-usage")); return true; }
                try {
                    int seconds = Integer.parseInt(args[2]);
                    if (seconds < 0) throw new NumberFormatException();
                    plugin.getConfig().set("reconnect-grace.seconds", seconds);
                    plugin.saveConfig();
                    sender.sendMessage(plugin.msg("grace-time-set", "{seconds}", String.valueOf(seconds)));
                } catch (NumberFormatException e) {
                    sender.sendMessage(NReg.color("&cЧисло секунд должно быть ≥ 0."));
                }
            }
            case "access" -> {
                if (args.length < 4) { sender.sendMessage(plugin.msg("grace-access-usage")); return true; }
                String target = args[2];
                boolean on = args[3].equalsIgnoreCase("on") || args[3].equalsIgnoreCase("true");
                pm.setAccess(target, PremiumManager.FEATURE_RECONNECT_GRACE, on);
                sender.sendMessage(plugin.msg(on ? "grace-access-granted" : "grace-access-revoked",
                        "{player}", target));
            }
            default -> sender.sendMessage(plugin.msg("grace-usage"));
        }
        return true;
    }

    // ==========================================================
    //  /nr <feature> enable|disable
    // ==========================================================

    private boolean handleFeatureToggle(CommandSender sender, String feature, String[] args) {
        if (!(sender instanceof Player p)) { sender.sendMessage(plugin.msg("player-only")); return true; }
        PremiumManager pm = plugin.getPremiumManager();
        if (!pm.hasAccess(p.getName(), feature)) {
            p.sendMessage(plugin.msg("premium-no-access"));
            return true;
        }
        if (args.length < 2) {
            boolean on = pm.isEnabled(p.getName(), feature);
            p.sendMessage(plugin.msg(on ? "premium-status-on" : "premium-status-off", "{feature}", feature));
            return true;
        }
        switch (args[1].toLowerCase()) {
            case "enable", "on", "true" -> {
                pm.setEnabled(p.getName(), feature, true);
                p.sendMessage(plugin.msg("premium-enabled", "{feature}", feature));
            }
            case "disable", "off", "false" -> {
                pm.setEnabled(p.getName(), feature, false);
                p.sendMessage(plugin.msg("premium-disabled", "{feature}", feature));
            }
            default -> p.sendMessage(plugin.msg("premium-usage"));
        }
        return true;
    }

    // ==========================================================
    //  /nr без аргументов — список своих функций
    // ==========================================================

    private void handleFeatureList(Player p) {
        PremiumManager pm = plugin.getPremiumManager();
        Set<String> features = pm.getAccessibleFeatures(p.getName());

        if (features.isEmpty()) {
            p.sendMessage(NReg.color("&6NReg &7– &f/nr cp <текущий> <новый>"));
            p.sendMessage(NReg.color("&7У вас нет доступных премиум-функций."));
            return;
        }
        p.sendMessage(NReg.color("&6Ваши премиум-функции:"));
        for (String f : features) {
            boolean on = pm.isEnabled(p.getName(), f);
            p.sendMessage(NReg.color(" &7- &f" + f + " &7: " + (on ? "&aвключена" : "&cвыключена")));
        }
        p.sendMessage(NReg.color("&7Управление: &f/nr <функция> <enable|disable>"));
    }

    // ==========================================================
    //  TAB-COMPLETE
    // ==========================================================

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        String name = cmd.getName().toLowerCase();

        if (name.equals("nr")) {
            if (args.length == 1) {
                out.add("help");
                out.add("cp");
                if (sender.hasPermission("nreg.admin")) {
                    out.add("reload");
                    out.add("bypass");
                    out.add("session");
                    out.add("grace");
                    out.add("whitelist");
                    out.add("debug");
                } else {
                    out.add("grace");
                }
                return filter(out, args[0]);
            }

            String sub = args[0].toLowerCase();

            if (sub.equals("bypass")) {
                if (args.length == 2) return filter(List.of("add", "remove", "list"), args[1]);
                if (args.length == 3 && (args[1].equalsIgnoreCase("add") || args[1].equalsIgnoreCase("remove"))) {
                    List<String> names = new ArrayList<>();
                    for (Player p : plugin.getServer().getOnlinePlayers()) names.add(p.getName());
                    names.addAll(auth.getBypassList());
                    return filter(names, args[2]);
                }
            }

            if (sub.equals("session")) {
                if (args.length == 2) return filter(List.of("on", "off", "time"), args[1]);
                if (args.length == 3 && args[1].equalsIgnoreCase("time"))
                    return filter(List.of("1", "6", "12", "24", "72", "168"), args[2]);
            }

            if (sub.equals("grace")) {
                if (args.length == 2) {
                    List<String> opts = new ArrayList<>(List.of("enable", "disable"));
                    if (sender.hasPermission("nreg.admin")) {
                        opts.addAll(List.of("on", "off", "time", "access"));
                    }
                    return filter(opts, args[1]);
                }
                if (args.length == 3 && args[1].equalsIgnoreCase("time"))
                    return filter(List.of("15", "30", "60", "120", "300"), args[2]);
                if (args.length == 3 && args[1].equalsIgnoreCase("access")) {
                    List<String> names = new ArrayList<>();
                    for (Player p : plugin.getServer().getOnlinePlayers()) names.add(p.getName());
                    return filter(names, args[2]);
                }
                if (args.length == 4 && args[1].equalsIgnoreCase("access"))
                    return filter(List.of("on", "off"), args[3]);
            }

            if (sub.equals("whitelist") || sub.equals("wl")) {
                if (args.length == 2) return filter(List.of("on", "off", "add", "remove", "list"), args[1]);
                if (args.length == 3 && (args[1].equalsIgnoreCase("add") || args[1].equalsIgnoreCase("remove"))) {
                    List<String> names = new ArrayList<>();
                    for (Player p : plugin.getServer().getOnlinePlayers()) names.add(p.getName());
                    names.addAll(plugin.getWhitelistManager().getPlayers());
                    return filter(names, args[2]);
                }
            }

            if (sub.equals("cp") || sub.equals("changepassword")) return List.of();

            String feature = PremiumManager.resolveFeature(sub);
            if (feature != null && args.length == 2) {
                return filter(List.of("enable", "disable"), args[1]);
            }
        }

        if (name.equals("login") || name.equals("register")) return List.of();

        return out;
    }

    private List<String> filter(List<String> options, String prefix) {
        String p = prefix.toLowerCase();
        List<String> result = new ArrayList<>();
        for (String o : options) {
            if (o.toLowerCase().startsWith(p)) result.add(o);
        }
        return result;
    }

    // ==========================================================
    //  Утилиты
    // ==========================================================

    private String state(boolean on) {
        return on ? "&aвкл" : "&cвыкл";
    }
}