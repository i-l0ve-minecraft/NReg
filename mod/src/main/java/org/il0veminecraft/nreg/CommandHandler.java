package org.il0veminecraft.nreg;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * Команды NReg:
 *   /nr, /nreg       — основная команда (help, reload, cp, bypass, session, grace, whitelist, debug, фичи)
 *   /login, /l, /log — вход
 *   /register, /r, /reg — регистрация
 */
public class CommandHandler {

    private final NReg plugin;
    private final AuthManager auth;

    public CommandHandler(NReg plugin) {
        this.plugin = plugin;
        this.auth = plugin.getAuthManager();
    }

    // ==========================================================
    //  РЕГИСТРАЦИЯ КОМАНД (Brigadier)
    // ==========================================================

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        LiteralArgumentBuilder<CommandSourceStack> nr = Commands.literal("nr")
                .executes(ctx -> run(ctx.getSource(), "nr", new String[0]))
                .then(Commands.argument("args", StringArgumentType.greedyString())
                        .suggests(CommandHandler::suggest)
                        .executes(ctx -> run(ctx.getSource(), "nr",
                                split(StringArgumentType.getString(ctx, "args")))));
        var nrNode = dispatcher.register(nr);
        dispatcher.register(Commands.literal("nreg").redirect(nrNode));

        var loginNode = dispatcher.register(Commands.literal("login")
                .executes(ctx -> run(ctx.getSource(), "login", new String[0]))
                .then(Commands.argument("args", StringArgumentType.greedyString())
                        .executes(ctx -> run(ctx.getSource(), "login",
                                split(StringArgumentType.getString(ctx, "args"))))));
        dispatcher.register(Commands.literal("l").redirect(loginNode));
        dispatcher.register(Commands.literal("log").redirect(loginNode));

        var registerNode = dispatcher.register(Commands.literal("register")
                .executes(ctx -> run(ctx.getSource(), "register", new String[0]))
                .then(Commands.argument("args", StringArgumentType.greedyString())
                        .executes(ctx -> run(ctx.getSource(), "register",
                                split(StringArgumentType.getString(ctx, "args"))))));
        dispatcher.register(Commands.literal("r").redirect(registerNode));
        dispatcher.register(Commands.literal("reg").redirect(registerNode));
    }

    private static String[] split(String raw) {
        if (raw == null) return new String[0];
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return new String[0];
        return trimmed.split("\\s+");
    }

    private static int run(CommandSourceStack sender, String name, String[] args) {
        NReg plugin = NReg.getInstance();
        if (plugin == null || plugin.getAuthManager() == null) return 0;
        return new CommandHandler(plugin).handle(sender, name, args);
    }

    // ==========================================================
    //  EXECUTE
    // ==========================================================

    private int handle(CommandSourceStack sender, String name, String[] args) {
        if (name.equals("nr")) {
            if (args.length == 0) {
                ServerPlayer p = player(sender);
                if (p != null) handleFeatureList(p);
                else sendHelp(sender);
                return 1;
            }

            String sub = args[0].toLowerCase(Locale.ROOT);
            switch (sub) {
                case "help", "?" -> { sendHelp(sender); return 1; }
                case "reload" -> { return handleReload(sender) ? 1 : 0; }
                case "cp", "changepassword" -> { return handleChangePassword(sender, args) ? 1 : 0; }
                case "bypass" -> { return handleBypass(sender, args) ? 1 : 0; }
                case "session" -> { return handleSession(sender, args) ? 1 : 0; }
                case "grace" -> { return handleGrace(sender, args) ? 1 : 0; }
                case "whitelist", "wl" -> { return handleWhitelist(sender, args) ? 1 : 0; }
                case "debug" -> { return handleDebug(sender) ? 1 : 0; }
            }

            String feature = PremiumManager.resolveFeature(sub);
            if (feature != null) return handleFeatureToggle(sender, feature, args) ? 1 : 0;

            sender.sendSystemMessage(plugin.msg("unknown-command"));
            return 1;
        }

        if (name.equals("login")) {
            ServerPlayer p = player(sender);
            if (p == null) { sender.sendSystemMessage(plugin.msg("player-only")); return 1; }
            if (auth.isAuthenticated(p)) { p.sendSystemMessage(plugin.msg("login-already")); return 1; }
            if (args.length < 1) { p.sendSystemMessage(NReg.color("&cИспользование: /login <пароль>")); return 1; }
            if (!auth.isRegistered(p)) { p.sendSystemMessage(plugin.msg("register-prompt")); return 1; }

            if (auth.login(p, args[0])) {
                auth.setAuthenticated(p);
                p.sendSystemMessage(plugin.msg("login-success"));
                resetMovementSpeed(p);
            } else {
                p.sendSystemMessage(plugin.msg("login-wrong-password"));
            }
            return 1;
        }

        if (name.equals("register")) {
            ServerPlayer p = player(sender);
            if (p == null) { sender.sendSystemMessage(plugin.msg("player-only")); return 1; }
            if (auth.isAuthenticated(p) || auth.isRegistered(p)) { p.sendSystemMessage(plugin.msg("register-already")); return 1; }
            if (args.length < 2) { p.sendSystemMessage(NReg.color("&cИспользование: /register <пароль> <подтверждение>")); return 1; }
            if (args[0].length() < 4) { p.sendSystemMessage(plugin.msg("register-password-too-short")); return 1; }
            if (!args[0].equals(args[1])) { p.sendSystemMessage(plugin.msg("register-password-mismatch")); return 1; }

            if (auth.register(p, args[0])) {
                auth.setAuthenticated(p);
                p.sendSystemMessage(plugin.msg("register-success"));
                SiteBridge.refreshAuthCache();
                resetMovementSpeed(p);
            } else {
                p.sendSystemMessage(plugin.msg("register-error"));
            }
            return 1;
        }

        return 0;
    }

    // ==========================================================
    //  СБРОС СКОРОСТИ ДВИЖЕНИЯ
    // ==========================================================

    private void resetMovementSpeed(ServerPlayer p) {
        try {
            var attr = p.getAttribute(Attributes.MOVEMENT_SPEED);
            if (attr != null) attr.setBaseValue(0.1);
        } catch (Throwable ignored) {
        }
    }

    // ==========================================================
    //  /nr help
    // ==========================================================

    private void sendHelp(CommandSourceStack sender) {
        boolean admin = Perms.isAdmin(sender);
        boolean isPlayer = player(sender) != null;

        sender.sendSystemMessage(NReg.color("&6&l═══ NReg – Команды ═══"));
        sender.sendSystemMessage(NReg.color("&6Основное:"));
        if (isPlayer) {
            sender.sendSystemMessage(NReg.color(" &e/login &7<пароль> &f– войти"));
            sender.sendSystemMessage(NReg.color(" &e/register &7<пароль> <пароль> &f– зарегистрироваться"));
            sender.sendSystemMessage(NReg.color(" &e/nr cp &7<текущий> <новый> &f– сменить пароль"));
        }
        sender.sendSystemMessage(NReg.color(" &e/nr &f– список ваших премиум-функций"));
        sender.sendSystemMessage(NReg.color(" &e/nr grace &7[enable|disable] &f– управление grace"));

        if (admin) {
            sender.sendSystemMessage(NReg.color("&6Админ:"));
            sender.sendSystemMessage(NReg.color(" &e/nr reload &f– перезагрузить конфиги"));
            sender.sendSystemMessage(NReg.color(" &e/nr bypass &7<add|remove|list> [ник] &f– bypass-список"));
            sender.sendSystemMessage(NReg.color(" &e/nr session &7[on|off|time <ч>] &f– сессия по IP"));
            sender.sendSystemMessage(NReg.color(" &e/nr grace &7[on|off|time <сек>] &f– grace глобально"));
            sender.sendSystemMessage(NReg.color(" &e/nr grace access &7<ник> <on|off> &f– выдать доступ"));
            sender.sendSystemMessage(NReg.color(" &e/nr whitelist &7<on|off|add|remove|list> [ник] &f– whitelist"));
            sender.sendSystemMessage(NReg.color(" &e/nr debug &f– диагностика"));
        }
    }

    // ==========================================================
    //  /nr whitelist
    // ==========================================================

    private boolean handleWhitelist(CommandSourceStack sender, String[] args) {
        if (!Perms.isAdmin(sender)) { sender.sendSystemMessage(plugin.msg("admin-only")); return true; }
        WhitelistManager wl = plugin.getWhitelistManager();

        // Статус
        if (args.length == 1) {
            sender.sendSystemMessage(plugin.msg("whitelist-status-header"));
            sender.sendSystemMessage(plugin.msg("whitelist-status-global",
                    "{state}", state(wl.isEnabled())));
            sender.sendSystemMessage(plugin.msg("whitelist-status-count",
                    "{count}", String.valueOf(wl.size())));
            return true;
        }

        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "on" -> {
                wl.setEnabled(true);
                sender.sendSystemMessage(plugin.msg("whitelist-toggled-on"));
            }
            case "off" -> {
                wl.setEnabled(false);
                sender.sendSystemMessage(plugin.msg("whitelist-toggled-off"));
            }
            case "list" -> {
                List<String> list = wl.getPlayers();
                if (list.isEmpty()) {
                    sender.sendSystemMessage(plugin.msg("whitelist-empty"));
                } else {
                    sender.sendSystemMessage(plugin.msg("whitelist-list-header",
                            "{count}", String.valueOf(list.size())));
                    for (String s : list) {
                        sender.sendSystemMessage(plugin.msg("whitelist-list-entry", "{player}", s));
                    }
                }
            }
            case "add" -> {
                if (args.length < 3) { sender.sendSystemMessage(plugin.msg("whitelist-usage")); return true; }
                if (wl.add(args[2])) sender.sendSystemMessage(plugin.msg("whitelist-added", "{player}", args[2]));
                else sender.sendSystemMessage(plugin.msg("whitelist-already", "{player}", args[2]));
            }
            case "remove", "del", "delete" -> {
                if (args.length < 3) { sender.sendSystemMessage(plugin.msg("whitelist-usage")); return true; }
                if (wl.remove(args[2])) sender.sendSystemMessage(plugin.msg("whitelist-removed", "{player}", args[2]));
                else sender.sendSystemMessage(plugin.msg("whitelist-not-found", "{player}", args[2]));
            }
            default -> sender.sendSystemMessage(plugin.msg("whitelist-usage"));
        }
        return true;
    }

    // ==========================================================
    //  /nr debug
    // ==========================================================

    private boolean handleDebug(CommandSourceStack sender) {
        if (!Perms.isAdmin(sender)) { sender.sendSystemMessage(plugin.msg("admin-only")); return true; }
        WhitelistManager wl = plugin.getWhitelistManager();
        sender.sendSystemMessage(NReg.color("&6&l═══ NReg Diagnostics ═══"));
        sender.sendSystemMessage(NReg.color("&7Bypass-список: &f" + auth.getBypassList().size()));
        sender.sendSystemMessage(NReg.color("&7Session: &f" + (auth.isSessionEnabled() ? "вкл" : "выкл")
                + " &7(" + auth.getSessionHours() + " ч.)"));
        sender.sendSystemMessage(NReg.color("&7Grace: &f" + (auth.isGraceGloballyEnabled() ? "вкл" : "выкл")
                + " &7(" + auth.getGraceSeconds() + " сек.)"));
        sender.sendSystemMessage(NReg.color("&7Whitelist: &f" + (wl.isEnabled() ? "вкл" : "выкл")
                + " &7(" + wl.size() + " игроков)"));
        sender.sendSystemMessage(NReg.color("&7NingSite: &f"
                + (SiteBridge.isAvailable() ? "&aподключён" : "&7не установлен")));
        ServerPlayer p = player(sender);
        if (p != null) {
            sender.sendSystemMessage(NReg.color("&7Ваш статус: &f"
                    + (auth.isAuthenticated(p) ? "&aаутентифицирован" : "&cне аутентифицирован")));
        }
        return true;
    }

    // ==========================================================
    //  /nr reload
    // ==========================================================

    private boolean handleReload(CommandSourceStack sender) {
        if (!Perms.isAdmin(sender)) { sender.sendSystemMessage(plugin.msg("no-permission")); return true; }
        plugin.reloadAll();
        sender.sendSystemMessage(plugin.msg("reload-success"));
        return true;
    }

    // ==========================================================
    //  /nr cp
    // ==========================================================

    private boolean handleChangePassword(CommandSourceStack sender, String[] args) {
        ServerPlayer p = player(sender);
        if (p == null) { sender.sendSystemMessage(plugin.msg("player-only")); return true; }
        if (args.length < 3) { p.sendSystemMessage(plugin.msg("changepassword-usage")); return true; }
        if (!auth.isAuthenticated(p)) { p.sendSystemMessage(plugin.msg("must-login-first")); return true; }
        if (auth.changePassword(p, args[1], args[2])) {
            p.sendSystemMessage(plugin.msg("changepassword-success"));
            SiteBridge.refreshAuthCache();
        } else {
            p.sendSystemMessage(plugin.msg("changepassword-wrong-current"));
        }
        return true;
    }

    // ==========================================================
    //  /nr bypass
    // ==========================================================

    private boolean handleBypass(CommandSourceStack sender, String[] args) {
        if (!Perms.isAdmin(sender)) { sender.sendSystemMessage(plugin.msg("no-permission")); return true; }
        if (args.length < 2) {
            sender.sendSystemMessage(NReg.color("&6NReg &7– &f/nr bypass <add|remove|list> [ник]"));
            return true;
        }
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "list" -> {
                var list = auth.getBypassList();
                if (list.isEmpty()) {
                    sender.sendSystemMessage(NReg.color("&eСписок bypass пуст."));
                } else {
                    sender.sendSystemMessage(NReg.color("&6Bypass-список &7(" + list.size() + "):"));
                    for (String s : list) sender.sendSystemMessage(NReg.color(" &7- &f" + s));
                }
            }
            case "add" -> {
                if (args.length < 3) { sender.sendSystemMessage(NReg.color("&cИспользование: /nr bypass add <ник|UUID>")); return true; }
                if (auth.addBypass(args[2])) sender.sendSystemMessage(NReg.color("&aДобавлен: &f" + args[2]));
                else sender.sendSystemMessage(NReg.color("&cУже в списке: &f" + args[2]));
            }
            case "remove", "del", "delete" -> {
                if (args.length < 3) { sender.sendSystemMessage(NReg.color("&cИспользование: /nr bypass remove <ник|UUID>")); return true; }
                if (auth.removeBypass(args[2])) sender.sendSystemMessage(NReg.color("&aУдалён: &f" + args[2]));
                else sender.sendSystemMessage(NReg.color("&cНе найден: &f" + args[2]));
            }
            default -> sender.sendSystemMessage(NReg.color("&cИспользуйте add|remove|list."));
        }
        return true;
    }

    // ==========================================================
    //  /nr session
    // ==========================================================

    private boolean handleSession(CommandSourceStack sender, String[] args) {
        if (!Perms.isAdmin(sender)) { sender.sendSystemMessage(plugin.msg("admin-only")); return true; }

        if (args.length == 1) {
            sender.sendSystemMessage(plugin.msg("session-status-header"));
            sender.sendSystemMessage(plugin.msg("session-status-global", "{state}",
                    state(plugin.getConfig().getBoolean("session.enabled", true))));
            sender.sendSystemMessage(plugin.msg("session-status-time", "{hours}",
                    String.valueOf(auth.getSessionHours())));
            sender.sendSystemMessage(plugin.msg("session-status-refresh", "{state}",
                    state(plugin.getConfig().getBoolean("session.refresh-on-join", true))));
            return true;
        }

        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "on" -> {
                plugin.getConfig().set("session.enabled", true);
                plugin.saveConfig();
                sender.sendSystemMessage(plugin.msg("session-toggled-on"));
            }
            case "off" -> {
                plugin.getConfig().set("session.enabled", false);
                plugin.saveConfig();
                sender.sendSystemMessage(plugin.msg("session-toggled-off"));
            }
            case "time" -> {
                if (args.length < 3) { sender.sendSystemMessage(plugin.msg("session-usage")); return true; }
                try {
                    int hours = Integer.parseInt(args[2]);
                    if (hours < 0) throw new NumberFormatException();
                    plugin.getConfig().set("session.duration-hours", hours);
                    plugin.saveConfig();
                    sender.sendSystemMessage(plugin.msg("session-time-set", "{hours}", String.valueOf(hours)));
                } catch (NumberFormatException e) {
                    sender.sendSystemMessage(NReg.color("&cЧисло часов должно быть ≥ 0."));
                }
            }
            default -> sender.sendSystemMessage(plugin.msg("session-usage"));
        }
        return true;
    }

    // ==========================================================
    //  /nr grace
    // ==========================================================

    private boolean handleGrace(CommandSourceStack sender, String[] args) {
        PremiumManager pm = plugin.getPremiumManager();

        if (args.length == 1) {
            sender.sendSystemMessage(plugin.msg("grace-status-header"));
            sender.sendSystemMessage(plugin.msg("grace-status-global", "{state}",
                    state(plugin.getConfig().getBoolean("reconnect-grace.enabled", true))));
            sender.sendSystemMessage(plugin.msg("grace-status-time", "{seconds}",
                    String.valueOf(auth.getGraceSeconds())));
            ServerPlayer p = player(sender);
            if (p != null) {
                String name = p.getGameProfile().getName();
                if (!pm.hasAccess(name, PremiumManager.FEATURE_RECONNECT_GRACE)) {
                    p.sendSystemMessage(NReg.color(" &7- У вас: &7нет доступа"));
                } else {
                    boolean on = pm.isEnabled(name, PremiumManager.FEATURE_RECONNECT_GRACE);
                    p.sendSystemMessage(NReg.color(" &7- У вас: " + (on ? "&aвключено" : "&cвыключено")));
                }
            }
            return true;
        }

        String action = args[1].toLowerCase(Locale.ROOT);

        if (action.equals("enable") || action.equals("disable")) {
            ServerPlayer p = player(sender);
            if (p == null) { sender.sendSystemMessage(plugin.msg("player-only")); return true; }
            String name = p.getGameProfile().getName();
            if (!pm.hasAccess(name, PremiumManager.FEATURE_RECONNECT_GRACE)) {
                p.sendSystemMessage(plugin.msg("premium-no-access"));
                return true;
            }
            boolean value = action.equals("enable");
            pm.setEnabled(name, PremiumManager.FEATURE_RECONNECT_GRACE, value);
            p.sendSystemMessage(plugin.msg(value ? "premium-enabled" : "premium-disabled",
                    "{feature}", PremiumManager.FEATURE_RECONNECT_GRACE));
            return true;
        }

        if (!Perms.isAdmin(sender)) { sender.sendSystemMessage(plugin.msg("admin-only")); return true; }

        switch (action) {
            case "on" -> {
                plugin.getConfig().set("reconnect-grace.enabled", true);
                plugin.saveConfig();
                sender.sendSystemMessage(plugin.msg("grace-toggled-on"));
            }
            case "off" -> {
                plugin.getConfig().set("reconnect-grace.enabled", false);
                plugin.saveConfig();
                sender.sendSystemMessage(plugin.msg("grace-toggled-off"));
            }
            case "time" -> {
                if (args.length < 3) { sender.sendSystemMessage(plugin.msg("grace-usage")); return true; }
                try {
                    int seconds = Integer.parseInt(args[2]);
                    if (seconds < 0) throw new NumberFormatException();
                    plugin.getConfig().set("reconnect-grace.seconds", seconds);
                    plugin.saveConfig();
                    sender.sendSystemMessage(plugin.msg("grace-time-set", "{seconds}", String.valueOf(seconds)));
                } catch (NumberFormatException e) {
                    sender.sendSystemMessage(NReg.color("&cЧисло секунд должно быть ≥ 0."));
                }
            }
            case "access" -> {
                if (args.length < 4) { sender.sendSystemMessage(plugin.msg("grace-access-usage")); return true; }
                String target = args[2];
                boolean on = args[3].equalsIgnoreCase("on") || args[3].equalsIgnoreCase("true");
                pm.setAccess(target, PremiumManager.FEATURE_RECONNECT_GRACE, on);
                sender.sendSystemMessage(plugin.msg(on ? "grace-access-granted" : "grace-access-revoked",
                        "{player}", target));
            }
            default -> sender.sendSystemMessage(plugin.msg("grace-usage"));
        }
        return true;
    }

    // ==========================================================
    //  /nr <feature> enable|disable
    // ==========================================================

    private boolean handleFeatureToggle(CommandSourceStack sender, String feature, String[] args) {
        ServerPlayer p = player(sender);
        if (p == null) { sender.sendSystemMessage(plugin.msg("player-only")); return true; }
        PremiumManager pm = plugin.getPremiumManager();
        String name = p.getGameProfile().getName();
        if (!pm.hasAccess(name, feature)) {
            p.sendSystemMessage(plugin.msg("premium-no-access"));
            return true;
        }
        if (args.length < 2) {
            boolean on = pm.isEnabled(name, feature);
            p.sendSystemMessage(plugin.msg(on ? "premium-status-on" : "premium-status-off", "{feature}", feature));
            return true;
        }
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "enable", "on", "true" -> {
                pm.setEnabled(name, feature, true);
                p.sendSystemMessage(plugin.msg("premium-enabled", "{feature}", feature));
            }
            case "disable", "off", "false" -> {
                pm.setEnabled(name, feature, false);
                p.sendSystemMessage(plugin.msg("premium-disabled", "{feature}", feature));
            }
            default -> p.sendSystemMessage(plugin.msg("premium-usage"));
        }
        return true;
    }

    // ==========================================================
    //  /nr без аргументов — список своих функций
    // ==========================================================

    private void handleFeatureList(ServerPlayer p) {
        PremiumManager pm = plugin.getPremiumManager();
        String name = p.getGameProfile().getName();
        Set<String> features = pm.getAccessibleFeatures(name);

        if (features.isEmpty()) {
            p.sendSystemMessage(NReg.color("&6NReg &7– &f/nr cp <текущий> <новый>"));
            p.sendSystemMessage(NReg.color("&7У вас нет доступных премиум-функций."));
            return;
        }
        p.sendSystemMessage(NReg.color("&6Ваши премиум-функции:"));
        for (String f : features) {
            boolean on = pm.isEnabled(name, f);
            p.sendSystemMessage(NReg.color(" &7- &f" + f + " &7: " + (on ? "&aвключена" : "&cвыключена")));
        }
        p.sendSystemMessage(NReg.color("&7Управление: &f/nr <функция> <enable|disable>"));
    }

    // ==========================================================
    //  TAB-COMPLETE
    // ==========================================================

    private static CompletableFuture<Suggestions> suggest(CommandContext<CommandSourceStack> ctx, SuggestionsBuilder builder) {
        NReg plugin = NReg.getInstance();
        if (plugin == null || plugin.getAuthManager() == null) return builder.buildFuture();
        CommandSourceStack source = ctx.getSource();

        String input = builder.getInput();
        int cursor = Math.min(input.length(), builder.getStart() + builder.getRemaining().length());
        String before = input.substring(0, cursor);
        boolean trailingSpace = !before.isEmpty() && Character.isWhitespace(before.charAt(before.length() - 1));

        String trimmed = before.trim();
        String[] all = trimmed.isEmpty() ? new String[0] : trimmed.split("\\s+");
        List<String> args = new ArrayList<>();
        for (int i = 1; i < all.length; i++) args.add(all[i]); // пропускаем название команды

        String typed;
        if (trailingSpace) {
            typed = "";
        } else if (!args.isEmpty()) {
            typed = args.remove(args.size() - 1);
        } else {
            typed = "";
        }

        for (String s : completions(plugin, source, args.toArray(new String[0]), typed)) {
            builder.suggest(s);
        }
        return builder.buildFuture();
    }

    private static List<String> completions(NReg plugin, CommandSourceStack sender, String[] args, String typed) {
        List<String> out = new ArrayList<>();
        boolean admin = Perms.isAdmin(sender);

        if (args.length == 0) {
            out.add("help");
            out.add("cp");
            if (admin) {
                out.add("reload");
                out.add("bypass");
                out.add("session");
                out.add("grace");
                out.add("whitelist");
                out.add("debug");
            } else {
                out.add("grace");
            }
            return filter(out, typed);
        }

        String sub = args[0].toLowerCase(Locale.ROOT);

        if (sub.equals("bypass")) {
            if (args.length == 1) return filter(List.of("add", "remove", "list"), typed);
            if (args.length == 2 && (args[1].equalsIgnoreCase("add") || args[1].equalsIgnoreCase("remove"))) {
                List<String> names = onlineNames(plugin);
                names.addAll(plugin.getAuthManager().getBypassList());
                return filter(names, typed);
            }
        }

        if (sub.equals("session")) {
            if (args.length == 1) return filter(List.of("on", "off", "time"), typed);
            if (args.length == 2 && args[1].equalsIgnoreCase("time"))
                return filter(List.of("1", "6", "12", "24", "72", "168"), typed);
        }

        if (sub.equals("grace")) {
            if (args.length == 1) {
                List<String> opts = new ArrayList<>(List.of("enable", "disable"));
                if (admin) {
                    opts.addAll(List.of("on", "off", "time", "access"));
                }
                return filter(opts, typed);
            }
            if (args.length == 2 && args[1].equalsIgnoreCase("time"))
                return filter(List.of("15", "30", "60", "120", "300"), typed);
            if (args.length == 2 && args[1].equalsIgnoreCase("access")) {
                return filter(onlineNames(plugin), typed);
            }
            if (args.length == 3 && args[1].equalsIgnoreCase("access"))
                return filter(List.of("on", "off"), typed);
        }

        if (sub.equals("whitelist") || sub.equals("wl")) {
            if (args.length == 1) return filter(List.of("on", "off", "add", "remove", "list"), typed);
            if (args.length == 2 && (args[1].equalsIgnoreCase("add") || args[1].equalsIgnoreCase("remove"))) {
                List<String> names = onlineNames(plugin);
                names.addAll(plugin.getWhitelistManager().getPlayers());
                return filter(names, typed);
            }
        }

        if (sub.equals("cp") || sub.equals("changepassword")) return List.of();

        String feature = PremiumManager.resolveFeature(sub);
        if (feature != null && args.length == 1) {
            return filter(List.of("enable", "disable"), typed);
        }
        return List.of();
    }

    private static List<String> onlineNames(NReg plugin) {
        List<String> names = new ArrayList<>();
        if (plugin.getServer() != null) {
            for (ServerPlayer p : plugin.getServer().getPlayerList().getPlayers()) {
                names.add(p.getGameProfile().getName());
            }
        }
        return names;
    }

    private static List<String> filter(List<String> options, String prefix) {
        String p = prefix.toLowerCase(Locale.ROOT);
        List<String> result = new ArrayList<>();
        for (String o : options) {
            if (o.toLowerCase(Locale.ROOT).startsWith(p)) result.add(o);
        }
        return result;
    }

    // ==========================================================
    //  Утилиты
    // ==========================================================

    private static ServerPlayer player(CommandSourceStack source) {
        return source.getEntity() instanceof ServerPlayer p ? p : null;
    }

    private String state(boolean on) {
        return on ? "&aвкл" : "&cвыкл";
    }
}
