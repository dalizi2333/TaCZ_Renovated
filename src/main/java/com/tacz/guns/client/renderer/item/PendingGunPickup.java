package com.tacz.guns.client.renderer.item;

import net.minecraft.client.particle.ItemPickupParticle;
import net.minecraft.resources.Identifier;

/** Client-only bridge from the vanilla pickup packet to this level's particle engine. */
public interface PendingGunPickup {
    record Entry(ItemPickupParticle particle, Identifier key, long revision) {}

    void tacz$pendingGun(ItemPickupParticle particle, Identifier key);
}
