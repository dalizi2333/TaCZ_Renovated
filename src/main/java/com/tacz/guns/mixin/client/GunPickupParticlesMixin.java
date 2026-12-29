package com.tacz.guns.mixin.client;

import com.tacz.guns.client.renderer.item.ItemSkins;
import com.tacz.guns.client.renderer.item.PendingGunPickup;
import cn.sh1rocu.tacz.compat.meshloader.render.PolyMeshGpuRenderer;
import net.minecraft.client.Camera;
import net.minecraft.client.particle.ItemPickupParticle;
import net.minecraft.client.particle.ItemPickupParticleGroup;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.state.level.ParticlesRenderState;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.Queue;

/** A packet can remove the entity several frames before tick() promotes the pickup particle. */
@Mixin(ParticleEngine.class)
abstract class GunPickupParticlesMixin implements PendingGunPickup {
    @Shadow @Final private Queue<Particle> particlesToAdd;
    @Unique private final ArrayList<PendingGunPickup.Entry> tacz$pickups = new ArrayList<>();
    @Unique private ItemPickupParticleGroup tacz$initialPoses;

    @Override
    public void tacz$pendingGun(ItemPickupParticle particle, Identifier key) {
        if (particlesToAdd.contains(particle))
            tacz$pickups.add(new PendingGunPickup.Entry(particle, key, ItemSkins.revision(key)));
    }

    @Inject(method = "extract", at = @At("TAIL"))
    private void tacz$extractPending(ParticlesRenderState out, Frustum frustum, Camera camera,
                                     float partialTickTime, CallbackInfo ci) {
        if (tacz$pickups.isEmpty() || !PolyMeshGpuRenderer.shouldSubmitGpuWorld()) return;
        if (tacz$initialPoses == null) tacz$initialPoses = new ItemPickupParticleGroup((ParticleEngine) (Object) this);
        try {
            for (var entry : tacz$pickups) {
                if (!entry.particle().isAlive() || ItemSkins.model(entry.key()) == null
                        || ItemSkins.revision(entry.key()) != entry.revision()) continue;
                tacz$initialPoses.add(entry.particle());
                if (PolyMeshGpuRenderer.observer != null) PolyMeshGpuRenderer.observer.pendingPickup(entry.key());
            }
            // Sample only the start pose. The vanilla queue retains sole ownership of ticking and removal.
            if (!tacz$initialPoses.isEmpty()) out.add(tacz$initialPoses.extractRenderState(frustum, camera, 0));
        } finally {
            // extractRenderState copied the instances. Never retain a former level or its particles here.
            tacz$initialPoses.getAll().clear();
        }
    }

    @Inject(method = {"tick", "clearParticles"}, at = @At("RETURN"))
    private void tacz$clearPending(CallbackInfo ci) {
        tacz$pickups.clear();
    }
}
