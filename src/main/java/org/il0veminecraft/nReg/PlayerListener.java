package org.il0veminecraft.nReg;

import io.papermc.paper.event.player.AsyncChatEvent;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.*;

public class PlayerListener implements Listener {

    private final NReg plugin;
    private final AuthManager auth;

    public PlayerListener(NReg plugin) {
        this.plugin = plugin;
        this.auth = plugin.getAuthManager();
    }

    // ==========================================================
    //  PRE-LOGIN: whitelist + авто-вход
    // ==========================================================

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        // 1) Проверка whitelist
        WhitelistManager wl = plugin.getWhitelistManager();
        if (wl != null && wl.isEnabled()) {
            if (!wl.isAllowed(event.getName(), event.getUniqueId())) {
                event.disallow(
                        AsyncPlayerPreLoginEvent.Result.KICK_WHITELIST,
                        plugin.rawMsg("whitelist-kick")
                );
                return;
            }
        }

        // 2) Проверка авто-входа
        try {
            String ip = event.getAddress().getHostAddress();
            String reason = auth.checkPreLogin(
                    event.getName(),
                    event.getUniqueId(),
                    ip
            );

            // 2.1) Автовход из лаунчера: NingSite выдал одноразовый пропуск на этот ник+IP.
            if (reason == null
                    && plugin.getConfig().getBoolean("launcher-autologin.enabled", true)
                    && auth.hasAccount(event.getName())
                    && SiteBridge.consumeGrant(event.getName(), ip)) {
                reason = "launcher";
            }

            if (reason != null) {
                auth.markPreAuth(event.getUniqueId(), reason);
            }
        } catch (Throwable ignored) {}
    }

    // ==========================================================
    //  JOIN
    // ==========================================================

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        String reason = auth.consumePreAuth(player.getUniqueId());

        if (reason != null) {
            auth.setAuthenticated(player);
            player.sendMessage(plugin.msg(reason + "-login-success"));
        } else {
            auth.setUnauthenticated(player);
            String key = auth.isRegistered(player) ? "login-prompt" : "register-prompt";
            player.sendMessage(plugin.msg(key));
        }
    }

    // ==========================================================
    //  QUIT
    // ==========================================================

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        if (auth.isAuthenticated(player)) {
            auth.markGrace(player);
        }
        auth.clearPreAuth(player.getUniqueId());
        auth.clearCache(player.getUniqueId());
    }

    // ==========================================================
    //  Блокировки до аутентификации
    // ==========================================================

    @EventHandler(priority = EventPriority.LOWEST)
    public void onMove(PlayerMoveEvent event) {
        if (!plugin.getConfig().getBoolean("restrictions.movement", true)) return;
        if (auth.isAuthenticated(event.getPlayer())) return;
        if (event.hasChangedBlock()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        if (!plugin.getConfig().getBoolean("restrictions.commands", true)) return;
        if (auth.isAuthenticated(event.getPlayer())) return;

        String msg = event.getMessage().toLowerCase();
        if (msg.startsWith("/login") || msg.startsWith("/l ") || msg.startsWith("/log ")
                || msg.startsWith("/register") || msg.startsWith("/r ")
                || msg.startsWith("/reg ")) {
            return;
        }
        event.setCancelled(true);
        event.getPlayer().sendMessage(plugin.msg("must-auth"));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncChatEvent event) {
        if (!plugin.getConfig().getBoolean("restrictions.chat", true)) return;
        if (auth.isAuthenticated(event.getPlayer())) return;
        event.setCancelled(true);
        event.getPlayer().sendMessage(plugin.msg("must-auth"));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInventoryOpen(InventoryOpenEvent event) {
        if (!plugin.getConfig().getBoolean("restrictions.inventory", true)) return;
        if (event.getPlayer() instanceof Player p && !auth.isAuthenticated(p)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBlockBreak(BlockBreakEvent event) {
        if (!plugin.getConfig().getBoolean("restrictions.block-break", true)) return;
        if (!auth.isAuthenticated(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (!plugin.getConfig().getBoolean("restrictions.block-place", true)) return;
        if (!auth.isAuthenticated(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent event) {
        if (!plugin.getConfig().getBoolean("restrictions.block-interact", true)) return;
        if (!auth.isAuthenticated(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onTarget(EntityTargetEvent event) {
        if (!plugin.getConfig().getBoolean("protection.mobs-ignore", true)) return;
        if (event.getTarget() instanceof Player p && !auth.isAuthenticated(p)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player p)) return;
        if (auth.isAuthenticated(p)) return;
        String path = "protection.damage." + event.getCause().name().toLowerCase();
        if (plugin.getConfig().getBoolean(path, true)) event.setCancelled(true);
    }
}