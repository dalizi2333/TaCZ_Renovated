package com.tacz.guns.probe.mixin;

import com.tacz.guns.probe.FlywheelProbe;
import net.minecraft.client.gui.render.GuiItemAtlas;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.item.TrackingItemStackRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GuiItemAtlas.class)
abstract class GuiItemAtlasMixin {
    @Inject(method = "getOrUpdate", at = @At("RETURN"))
    private void probe$lookup(TrackingItemStackRenderState state, CallbackInfoReturnable<GuiItemAtlas.SlotView> result) {
        if (result.getReturnValue() != null) FlywheelProbe.atlas(state, false);
    }

    @Inject(method = "drawToSlot", at = @At("HEAD"))
    private void probe$redraw(int x, int y, boolean clear, ItemStackRenderState state, CallbackInfo ci) {
        FlywheelProbe.atlas(state, true);
    }
}
