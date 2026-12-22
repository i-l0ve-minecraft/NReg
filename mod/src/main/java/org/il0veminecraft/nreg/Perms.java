package org.il0veminecraft.nreg;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.server.permission.PermissionAPI;
import net.neoforged.neoforge.server.permission.events.PermissionGatherEvent;
import net.neoforged.neoforge.server.permission.nodes.PermissionNode;
import net.neoforged.neoforge.server.permission.nodes.PermissionTypes;

/**
 * Права через NeoForge Permission API:
 *   nreg.admin — доступ к админ-командам NReg (по умолчанию — оператор, уровень 2).
 */
final class Perms {

    private Perms() {}

    static final PermissionNode<Boolean> ADMIN = new PermissionNode<>(
            "nreg", "admin", PermissionTypes.BOOLEAN,
            (player, uuid, ctx) -> player != null ? player.hasPermissions(2) : false
    );

    static void register(PermissionGatherEvent.Nodes event) {
        event.addNodes(ADMIN);
    }

    static boolean isAdmin(CommandSourceStack source) {
        if (source.getEntity() instanceof ServerPlayer p) {
            try {
                if (Boolean.TRUE.equals(PermissionAPI.getPermission(p, ADMIN))) return true;
            } catch (Throwable ignored) {
            }
            return p.hasPermissions(2);
        }
        return source.hasPermission(2);
    }
}
