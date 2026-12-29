package com.tacz.guns;

import com.tacz.guns.compat.meshloader.core.ServerSkinCompiler;
import net.neoforged.fml.common.Mod;

/** Own only the AIC codec. The tacz entry points retain all item, gameplay and client registration. */
@Mod("tacz_aic")
public final class AicExtension {
    public AicExtension() {
        ServerSkinCompiler.install();
    }
}
