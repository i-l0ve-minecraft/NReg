package org.il0veminecraft.nreg;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.CommandEvent;
import net.neoforged.neoforge.event.ServerChatEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Слушатели событий NeoForge — порт PlayerListener из Paper-плагина:
 * whitelist и авто-вход при заходе, блокировки до аутентификации, защита от урона и мобов.
 */
public class PlayerListener {

    private final NReg plugin;
    private final AuthManager auth;

    /** Позиция, в которой игрок зашёл на сервер — к ней возвращаем неаутентифицированных. */
    private final Map<UUID, FreezePos> frozen = new ConcurrentHashMap<>();

    private record FreezePos(ServerLevel level, BlockPos block, double x, double y, double z) {}

    public PlayerListener(NReg plugin) {
        this.plugin = plugin;
        this.auth = plugin.getAuthManager();
    }

    // ==========================================================
    //  ВХОД: whitelist + авто-вход
    // ==========================================================

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;

        String name = player.getGameProfile().getName();
        UUID uuid = player.getUUID();
        String ip = player.getIpAddress();

        // 1) Проверка whitelist
        WhitelistManager wl = plugin.getWhitelistManager();
        if (wl != null && wl.isEnabled()) {
            if (!wl.isAllowed(name, uuid)) {
                player.connection.disconnect(plugin.rawMsg("whitelist-kick"));
                return;
            }
        }

        // Запоминаем точку входа для блокировки движения
        frozen.put(uuid, new FreezePos(player.serverLevel(), player.blockPosition(),
                player.getX(), player.getY(), player.getZ()));

        // 2) Проверка авто-входа
        String reason = null;
        try {
            reason = auth.checkPreLogin(name, uuid, ip);

            // 2.1) Автовход из лаунчера: NingSite выдал одноразовый пропуск на этот ник+IP.
            if (reason == null
                    && plugin.getConfig().getBoolean("launcher-autologin.enabled", true)
                    && auth.hasAccount(name)
                    && SiteBridge.consumeGrant(name, ip)) {
                reason = "launcher";
            }

            // 2.2) Премиум-автовход (лицензионный аккаунт).
            // Если ответ ещё не в кеше — проверка Mojang API уйдёт в фон и игрок войдёт чуть позже.
            if (reason == null) {
                reason = auth.tryPremiumAutoLogin(player);
            }
        } catch (Throwable t) {
            plugin.getLogger().warn("[NReg] Ошибка авто-входа для {}: {}", name, t.getMessage());
        }

        if (reason != null) {
            auth.setAuthenticated(player);
            String msgKey = reason.equals("premium") ? "premium-auto-login-success" : reason + "-login-success";
            player.sendSystemMessage(plugin.msg(msgKey));
        } else {
            auth.setUnauthenticated(player);
            String key = auth.isRegistered(player) ? "login-prompt" : "register-prompt";
            player.sendSystemMessage(plugin.msg(key));
        }
    }

    // ==========================================================
    //  ВЫХОД
    // ==========================================================

    @SubscribeEvent
    public void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (auth.isAuthenticated(player)) {
            auth.markGrace(player);
        }
        UUID uuid = player.getUUID();
        auth.clearPlayerState(uuid);
        auth.clearCache(uuid);
        frozen.remove(uuid);
    }

    @SubscribeEvent
    public void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (!auth.isAuthenticated(player)) {
            frozen.put(player.getUUID(), new FreezePos(player.serverLevel(), player.blockPosition(),
                    player.getX(), player.getY(), player.getZ()));
        }
    }

    // ==========================================================
    //  Блокировки до аутентификации (тик игрока)
    // ==========================================================

    @SubscribeEvent
    public void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        if (auth.isAuthenticated(p)) return;

        YamlConfig cfg = plugin.getConfig();

        // Движение: возвращаем игрока на точку входа, если он сменил блок
        if (cfg.getBoolean("restrictions.movement", true)) {
            FreezePos fp = frozen.get(p.getUUID());
            if (fp != null && (!p.blockPosition().equals(fp.block()) || p.serverLevel() != fp.level())) {
                p.teleportTo(fp.level, fp.x, fp.y, fp.z, p.getYRot(), p.getXRot());
                p.setDeltaMovement(Vec3.ZERO);
            }
        }

        // Инвентари: закрываем любой открытый контейнер
        if (cfg.getBoolean("restrictions.inventory", true)) {
            if (p.containerMenu != p.inventoryMenu) {
                p.closeContainer();
            }
        }
    }

    // ==========================================================
    //  Блокировка команд
    // ==========================================================

    @SubscribeEvent
    public void onCommand(CommandEvent event) {
        if (!plugin.getConfig().getBoolean("restrictions.commands", true)) return;
        if (!(event.getParseResults().getContext().getSource().getEntity() instanceof ServerPlayer p)) return;
        if (auth.isAuthenticated(p)) return;

        String raw = event.getParseResults().getReader().getString().trim();
        if (raw.startsWith("/")) raw = raw.substring(1);
        String cmd = raw.split("\\s+", 2)[0].toLowerCase(Locale.ROOT);

        if (cmd.equals("login") || cmd.equals("l") || cmd.equals("log")
                || cmd.equals("register") || cmd.equals("r") || cmd.equals("reg")) {
            return;
        }
        event.setCanceled(true);
        p.sendSystemMessage(plugin.msg("must-auth"));
    }

    // ==========================================================
    //  Блокировка чата
    // ==========================================================

    @SubscribeEvent
    public void onChat(ServerChatEvent event) {
        if (!plugin.getConfig().getBoolean("restrictions.chat", true)) return;
        ServerPlayer p = event.getPlayer();
        if (auth.isAuthenticated(p)) return;
        event.setCanceled(true);
        p.sendSystemMessage(plugin.msg("must-auth"));
    }

    // ==========================================================
    //  Блокировка ломания / установки блоков и взаимодействий
    // ==========================================================

    @SubscribeEvent
    public void onBlockBreak(BlockEvent.BreakEvent event) {
        if (!plugin.getConfig().getBoolean("restrictions.block-break", true)) return;
        if (event.getPlayer() instanceof ServerPlayer p && !auth.isAuthenticated(p)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onBlockPlace(BlockEvent.EntityPlaceEvent event) {
        if (!plugin.getConfig().getBoolean("restrictions.block-place", true)) return;
        if (event.getEntity() instanceof ServerPlayer p && !auth.isAuthenticated(p)) {
            event.setCanceled(true);
        }
    }

    private void handleInteract(PlayerEvent event) {
        if (!plugin.getConfig().getBoolean("restrictions.block-interact", true)) return;
        if (event.getEntity() instanceof ServerPlayer p && !auth.isAuthenticated(p)) {
            if (event instanceof net.neoforged.bus.api.ICancellableEvent cancellable) {
                cancellable.setCanceled(true);
            }
        }
    }

    @SubscribeEvent
    public void onInteractRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        handleInteract(event);
    }

    @SubscribeEvent
    public void onInteractRightClickItem(PlayerInteractEvent.RightClickItem event) {
        handleInteract(event);
    }

    @SubscribeEvent
    public void onInteractLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        handleInteract(event);
    }

    @SubscribeEvent
    public void onInteractEntity(PlayerInteractEvent.EntityInteract event) {
        handleInteract(event);
    }

    @SubscribeEvent
    public void onInteractEntitySpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        handleInteract(event);
    }

    // ==========================================================
    //  Защита: мобы не выбирают целью неаутентифицированного игрока
    // ==========================================================

    @SubscribeEvent
    public void onTarget(LivingChangeTargetEvent event) {
        if (!plugin.getConfig().getBoolean("protection.mobs-ignore", true)) return;
        if (event.getNewAboutToBeSetTarget() instanceof ServerPlayer p && !auth.isAuthenticated(p)) {
            event.setCanceled(true);
        }
    }

    // ==========================================================
    //  Защита: урон неаутентифицированному игроку
    // ==========================================================

    @SubscribeEvent
    public void onDamage(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        if (auth.isAuthenticated(p)) return;
        String key = damageConfigKey(event.getSource());
        if (plugin.getConfig().getBoolean("protection.damage." + key, true)) {
            event.setCanceled(true);
        }
    }

    /** Переводит vanilla damage type id в ключ config.yml (имена из Bukkit DamageCause). */
    static String damageConfigKey(DamageSource source) {
        String id = source.getMsgId();
        if (id == null) return "custom";
        return switch (id) {
            case "in_fire" -> "fire";
            case "on_fire" -> "fire_tick";
            case "lava" -> "lava";
            case "hot_floor" -> "hot_floor";
            case "in_wall" -> "suffocation";
            case "cramming" -> "cramming";
            case "drown" -> "drowning";
            case "starve" -> "starvation";
            case "cactus", "sweet_berry_bush", "stalagmite" -> "contact";
            case "fall" -> "fall";
            case "fly_into_wall" -> "fly_into_wall";
            case "out_of_world" -> "void";
            case "generic" -> "custom";
            case "magic", "indirect_magic" -> "magic";
            case "wither" -> "wither";
            case "dragon_breath" -> "dragon_breath";
            case "dry_out" -> "dryout";
            case "freeze" -> "freezing";
            case "outside_border" -> "world_border";
            case "generic_kill" -> "kill";
            case "mob_attack", "mob_attack_no_aggro", "sting" -> "entity_attack";
            case "arrow", "trident", "mob_projectile", "fireworks", "thrown", "spit",
                 "wind_charge", "breeze_wind_charge" -> "projectile";
            case "explosion" -> "block_explosion";
            case "player_explosion" -> "entity_explosion";
            case "sonic_boom" -> "sonic_boom";
            case "lightning_bolt" -> "lightning";
            case "falling_block", "falling_anvil", "falling_stalactite" -> "falling_block";
            case "thorns" -> "thorns";
            default -> "custom";
        };
    }
}
