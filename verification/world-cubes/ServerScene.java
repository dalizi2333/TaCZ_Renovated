package dev.engine_room.flywheel.actorcheck;

import com.tacz.guns.api.item.builder.GunItemBuilder;
import com.tacz.guns.api.item.gun.FireMode;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.Set;

import static dev.engine_room.flywheel.actorcheck.Control.*;

/** Stock TaCZ assets only. No additional model files, server accounts or network skins. */
final class ServerScene {
    private ArmorStand actor;
    private ItemEntity item;
    private int tick;

    void tick(ServerPlayer player) {
        check(++tick < 4200, "Timed out waiting for cube benchmark");
        if (tick < 14) return;
        if (actor == null) {
            var level = player.level();
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, 0, 0);
            check(player.teleportTo(level, 0.5, y, 0.5, Set.of(), 0, 10, true), "Teleport");
            player.setInvulnerable(true);
            player.getInventory().clearContent();
            var pistol = GunItemBuilder.create().setId(Identifier.parse(System.getProperty("cubes.model", "tacz:glock_17")))
                    .setFireMode(FireMode.SEMI).setAmmoCount(9).setAmmoInBarrel(true).build();
            actor = new ArmorStand(level, 0.5, y, 4);
            actor.setShowArms(true);
            actor.setYRot(110);
            actor.setItemSlot(EquipmentSlot.MAINHAND, pistol);
            item = new ItemEntity(level, 0.2, y + 0.1, 3.3, pistol.copy(), 0, 0, 0);
            item.setNeverPickUp();
            check(level.addFreshEntity(actor) && level.addFreshEntity(item), "Test actors missing");
            signal("cubes.ready");
        }
        if (has("cubes.release") && !actor.isRemoved()) {
            actor.discard();
            item.discard();
        }
    }

    void verify() {
        check(actor != null && actor.isRemoved() && item.isRemoved(), "Actors not removed");
    }
}
