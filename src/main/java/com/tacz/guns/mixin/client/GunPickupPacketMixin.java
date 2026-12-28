package com.tacz.guns.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.tacz.guns.client.renderer.item.ItemSkins;
import com.tacz.guns.client.renderer.item.PendingGunPickup;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.particle.ItemPickupParticle;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.network.protocol.game.ClientboundTakeItemEntityPacket;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ClientPacketListener.class)
abstract class GunPickupPacketMixin {
    @WrapOperation(method = "handleTakeItemEntity", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/particle/ParticleEngine;add(Lnet/minecraft/client/particle/Particle;)V"))
    private void tacz$queuePickup(ParticleEngine engine, Particle particle, Operation<Void> original,
                                  ClientboundTakeItemEntityPacket packet) {
        original.call(engine, particle);
        var level = Minecraft.getInstance().level;
        if (level == null || !(particle instanceof ItemPickupParticle pickup)
                || !(level.getEntity(packet.getItemId()) instanceof ItemEntity item)
                || packet.getAmount() < item.getItem().getCount()) return;
        // The stack is still intact here. Vanilla subtracts the pickup amount immediately afterwards.
        var key = ItemSkins.modelKey(item.getItem());
        if (key != null && Boolean.parseBoolean(System.getProperty("tacz.flywheel.enabled", "true")))
            ((PendingGunPickup) engine).tacz$pendingGun(pickup, key);
    }
}
