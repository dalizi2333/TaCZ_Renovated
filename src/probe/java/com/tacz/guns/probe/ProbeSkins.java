package com.tacz.guns.probe;

import com.mojang.blaze3d.platform.NativeImage;
import dev.engine_room.flywheel.api.skin.SkinPixels;
import dev.engine_room.flywheel.api.skin.SkinUpdate;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

final class ProbeSkins {
    private static final boolean JOINT = Boolean.getBoolean("tacz.flywheel.joint");

    // Only the isolated dev harness knows the optional peer. No reflective calls on the render path.
    private static Class<?> peer() throws ClassNotFoundException {
        return Class.forName("com.elfmcys.ysm.client.render.gpu.PlayerModels");
    }

    static void selectTemplate() {
        if (!JOINT) return;
        try {
            peer().getMethod("requestSkin", String.class).invoke(null, "@example");
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Missing YSM test adapter", failure);
        }
    }

    static void verifyPeer(long revision) {
        if (!JOINT) return;
        try {
            long installed = (long) peer().getMethod("sessionRevision").invoke(null);
            if (installed != revision) throw new IllegalStateException("Unexpected YSM revision " + installed);
            com.mojang.logging.LogUtils.getLogger().info("TACZ_YSM_SESSION_PASS revision={}", installed);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Missing YSM test adapter", failure);
        }
    }

    static java.util.concurrent.CompletableFuture<Integer> fetch(net.minecraft.server.MinecraftServer server,
                                                         java.util.UUID playerId, int port) {
        return java.util.concurrent.CompletableFuture.supplyAsync(() -> server.getPlayerList().getPlayer(playerId), server)
            .thenComposeAsync(player -> {
                var library = new dev.engine_room.flywheel.api.skin.LocalSkinLibrary(port);
                return library.load(System.getProperty("tacz.flywheel.asset"))
                        .whenComplete((result, error) -> library.close())
                        .thenApplyAsync(asset -> {
                            if (player == null || server.getPlayerList().getPlayer(playerId) != player)
                                throw new IllegalStateException("Stale skin request");
                            var adapter = Identifier.fromNamespaceAndPath("tacz", "display");
                            var target = Identifier.fromNamespaceAndPath("fwprobe", "gear");
                            var model = new dev.engine_room.flywheel.api.skin.SkinModelUpdate(adapter, target, 2, asset);
                            var buf = new net.minecraft.network.RegistryFriendlyByteBuf(
                                    io.netty.buffer.Unpooled.buffer(), player.registryAccess());
                            try {
                                var codec = dev.engine_room.flywheel.api.skin.SkinModelUpdate.CODEC;
                                codec.encode(buf, model);
                                model = codec.decode(buf);
                                if (buf.isReadable() || !model.sendTo(player)) throw new IllegalStateException("Model channel rejected");
                            } finally {
                                buf.release();
                            }
                            // A late flat-material packet must not replace the complete mesh.
                            new SkinUpdate(adapter, target, 1, null, null).sendTo(player);
                            return asset.vertexCount();
                        }, server);
            });
    }

    static void send(ServerPlayer player, boolean clear) {
        if (JOINT) {
            int[] colors = new int[64 * 64];
            java.util.Arrays.fill(colors, 0xff5b88f0);
            var avatar = new SkinUpdate(Identifier.fromNamespaceAndPath("ysm", "avatar"),
                    Identifier.fromNamespaceAndPath("ysm", "active"), clear ? 3 : 2,
                    clear ? null : new SkinPixels(64, 64, colors), null);
            if (!avatar.sendTo(player)) throw new IllegalStateException("Missing session channel");
        }
        var adapter = Identifier.fromNamespaceAndPath("tacz", "display");
        var target = Identifier.fromNamespaceAndPath("fwprobe", "gear");
        int[] paint = new int[32 * 8];
        int[] bands = {0x19e860, 0x086544, 0x293560, 0xffba54};
        for (int i = 0; i < paint.length; i++) {
            int x = i % 8, y = i / 32;
            int color = bands[(i % 32) / 8];
            if (x == 0 || y == 0) color += 0x001014;
            if (x == 7 || y == 7) color = (color & 0xfefefe) >> 1;
            paint[i] = 0xff000000 | color;
        }
        int[] badge = new int[16 * 16];
        for (int i = 0; i < badge.length; i++) {
            int x = Math.abs(2 * (i % 16) - 15), y = Math.abs(2 * (i / 16) - 15);
            int r = x * x + y * y;
            boolean tooth = (x <= 3 || y <= 3 || Math.abs(x-y) <= 2) && r < 245;
            if (r < 145 || tooth)
                badge[i] = r < 18 ? 0xffffd080 : r < 54 ? 0xff2b2054 : 0xfffc1ad8;
        }
        var green = new SkinPixels(32, 8, paint);
        var pink = new SkinPixels(16, 16, badge);
        var packet = new SkinUpdate(adapter, target, clear ? 3 : 2, clear ? null : green, clear ? null : pink);
        // Local connections can bypass wire encoding. Exercise the exact registered codec as well.
        var buf = new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(), player.registryAccess());
        try {
            SkinUpdate.CODEC.encode(buf, packet);
            packet = SkinUpdate.CODEC.decode(buf);
            if (buf.isReadable()) throw new IllegalStateException("Skin codec left trailing bytes");
        } finally {
            buf.release();
        }
        if (!packet.sendTo(player)) throw new IllegalStateException("Missing Flywheel skin channel");
        if (!new SkinUpdate(adapter, target, 1, pink, green).sendTo(player))
            throw new IllegalStateException("Could not send stale revision");
    }

    static void check(NativeImage image, boolean model) {
        int hand = 0, icon = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int argb = image.getPixel(x, y);
                int r = argb >> 16 & 255, g = argb >> 8 & 255, b = argb & 255;
                if (model) {
                    if (r > 105 && r > g * 1.12 && g > b * 1.4) {
                        if (y < image.getHeight() * 0.86) hand++;
                        if (y > image.getHeight() * 0.88 && x < image.getWidth() * 0.38) icon++;
                    }
                    continue;
                }
                if (y < image.getHeight() * 0.86 && g > 100 && g > r * 3 && g > b * 2) hand++;
                if (y > image.getHeight() * 0.88 && r > 140 && b > 140 && g < 70) icon++;
            }
        }
        if (hand < 1000 || icon < 80)
            throw new IllegalStateException("Session skin not visible, hand=" + hand + " icon=" + icon);
    }
}
