package com.tacz.guns;

import com.tacz.guns.api.item.IGun;
import com.tacz.guns.compat.meshloader.core.ServerSkinCompiler;
import dev.engine_room.flywheel.api.skin.ItemSkinInstance;
import net.minecraft.resources.Identifier;
import net.neoforged.fml.common.Mod;

/** Own only the AIC codec. The tacz entry points retain all item, gameplay and client registration. */
@Mod("tacz_aic")
public final class AicExtension {
    public AicExtension() {
        ServerSkinCompiler.install();
        ItemSkinInstance.registerHost(Identifier.fromNamespaceAndPath("tacz", "display"),
                stack -> stack.getItem() instanceof IGun gun ? gun.getGunId(stack) : null);
    }
}
