package com.tacz.guns.probe;

import com.mojang.logging.LogUtils;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.builder.AttachmentItemBuilder;
import com.tacz.guns.client.renderer.item.GunAppearanceScreen;
import com.tacz.guns.client.renderer.item.ItemSkins;
import dev.engine_room.flywheel.api.skin.ItemSkinInstance;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.ClientCommandHandler;

import java.io.IOException;
import java.nio.file.Files;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Integrated server only. Start with two unmarked guns. The screenshot contains only the specified local test asset. */
final class GunWardrobeProbe {
    private static final Identifier ADAPTER = Identifier.parse("tacz:display");
    private static final Identifier GEAR = Identifier.parse("fwprobe:gear");
    private final String name;
    private final boolean resume;
    private Identifier first, second;
    private int step, ticks, previews, handDraws, restored, original;
    private CompletableFuture<Void> screenshot, reload;

    static GunWardrobeProbe open() {
        var property = System.getProperty("tacz.flywheel.wardrobe", "").strip();
        return property.isEmpty() ? null : new GunWardrobeProbe(property);
    }

    private GunWardrobeProbe(String property) {
        resume = property.startsWith("resume:");
        name = resume ? property.substring(7) : property;
    }

    void equip(ServerPlayer player, ItemStack gun) {
        var host = (IGun) gun.getItem();
        player.getInventory().setSelectedSlot(0);
        player.getInventory().setItem(1, gun.copy());
        for (var id : new String[]{"muzzle", "grip", "scope"}) {
            var key = Identifier.fromNamespaceAndPath("fwprobe", id);
            host.installAttachment(gun, AttachmentItemBuilder.create().setId(key).build());
            var type = AttachmentType.valueOf(id.toUpperCase(Locale.ROOT));
            if (!key.equals(host.getAttachmentId(gun, type))) throw new AssertionError("Missing " + key);
        }
        if (resume) {
            try {
                var file = Minecraft.getInstance().gameDirectory.toPath().resolve("local-gun-instance.txt");
                ItemSkinInstance.mark(gun, ADAPTER, GEAR, UUID.fromString(Files.readString(file).trim()));
            } catch (IOException error) { throw new IllegalStateException(error); }
        }
    }

    void preview(Identifier key, int vertices) {
        if (vertices == 5784 && (resume ? "flywheel" : "tacz_aic").equals(key.getNamespace())) previews++;
    }

    void hand(int vertices) {
        if (vertices == 5784) {
            if (step == 0 && !resume) throw new AssertionError("Nonlocal test asset");
            handDraws++;
            if (reload != null && reload.isDone()) restored++;
        } else if (vertices == 264) original++;
    }

    private void advance() {
        step++;
        ticks = 0;
    }

    private static void command() {
        if (!ClientCommandHandler.runCommand("tacz_skins")) throw new AssertionError("Missing gun appearance command");
    }

    boolean tick(Minecraft client) {
        if (++ticks > 600) throw new AssertionError("Stalled gun wardrobe step=" + step + ", screen=" + client.screen
                + ", previews=" + previews + ", hands=" + handDraws + ", original=" + original + ", reloaded=" + restored);
        var inventory = client.player.getInventory();
        var gun = inventory.getItem(0);
        var other = inventory.getItem(1);
        if (!(gun.getItem() instanceof IGun host) || !(other.getItem() instanceof IGun)) return false;
        var key = ItemSkinInstance.target(gun, ADAPTER, GEAR);
        var otherKey = ItemSkinInstance.target(other, ADAPTER, GEAR);
        if (ItemSkins.modelKey(other) != null || ItemSkins.hasServerBinding(key)) throw new AssertionError("Cross-instance binding");
        if (first != null && !first.equals(key)) throw new AssertionError("Gun identity changed");
        if (second != null && !second.equals(otherKey)) throw new AssertionError("Second gun identity changed");
        if (step == 0) {
            if (client.screen != null || ticks < 140) return false;
            if (resume) {
                if (key == null || ItemSkins.model(key) == null || handDraws < 5) return false;
                first = key;
                ticks = 0;
                step = 8;
            } else {
                if (key != null || otherKey != null) throw new AssertionError("Unexpected premarked item");
                advance();
            }
            command();
        } else if (step == 1) {
            if (key == null || !(client.screen instanceof GunAppearanceScreen screen)) return false;
            first = key;
            if (click(screen, name)) advance();
        } else if (step == 2) {
            if (ItemSkins.modelKey(gun) != null || otherKey != null || handDraws != 0)
                throw new AssertionError("Browsing installed a finish");
            if (previews < 10 || ticks < 24 || !(client.screen instanceof GunAppearanceScreen screen)) return false;
            if (screenshot == null || !screenshot.isDone()) return false;
            screenshot.join();
            if (click(screen, label("apply"))) advance();
        } else if (step == 3) {
            if (client.screen != null || handDraws < 8 || ticks < 24) return false;
            if (!first.equals(ItemSkins.modelKey(gun)) || otherKey != null) throw new AssertionError("Wrong gun after apply");
            if (ItemSkins.model(first).asset.vertexCount() != 5784) throw new AssertionError("Unexpected finish");
            original = 0;
            inventory.setSelectedSlot(1);
            advance();
        } else if (step == 4) {
            if (ticks < 16) return false;
            if (inventory.getSelectedSlot() != 1 || original == 0) throw new AssertionError("Wrong selected slot");
            command();
            advance();
        } else if (step == 5) {
            if (otherKey == null || !(client.screen instanceof GunAppearanceScreen screen)) return false;
            if (otherKey.equals(first)) throw new AssertionError("Duplicate minted IDs");
            second = otherKey;
            if (click(screen, label("restore"))) advance();
        } else if (step == 6) {
            if (client.screen != null || ticks < 15) return false;
            if (ItemSkins.model(first) == null || ItemSkins.revision(second) != 0) throw new AssertionError("Wrong target cleared");
            inventory.setSelectedSlot(0);
            reload = client.reloadResourcePacks();
            advance();
        } else if (step == 7) {
            if (!reload.isDone() || restored < 6) return false;
            reload.join();
            if (!first.equals(ItemSkins.modelKey(gun)) || ItemSkins.revision(second) != 0)
                throw new AssertionError("Wrong target after resource reload");
            try {
                var local = client.gameDirectory.toPath();
                if (!Files.readString(local.resolve("config/tacz_aic/finishes.txt")).contains(first.getPath().substring(9)))
                    throw new AssertionError("Missing local preference");
                Files.writeString(local.resolve("local-gun-instance.txt"), first.getPath().substring(9));
            } catch (IOException error) { throw new IllegalStateException(error); }
            return finish(client, host, gun);
        } else if (step == 8) {
            if (screenshot == null || !screenshot.isDone()) return false;
            screenshot.join();
            if (client.screen instanceof GunAppearanceScreen screen && click(screen, label("base"))) advance();
        } else if (step == 9) {
            if (client.screen instanceof GunAppearanceScreen screen && click(screen, label("restore"))) {
                original = 0;
                advance();
            }
        } else {
            if (client.screen != null || ticks < 25 || original == 0) return false;
            if (ItemSkins.modelKey(gun) != null || ItemSkins.revision(first) != 0)
                throw new AssertionError("Original gun not restored");
            try {
                if (!Files.readString(client.gameDirectory.toPath().resolve("config/tacz_aic/finishes.txt")).isBlank())
                    throw new AssertionError("Stale local preference");
            } catch (IOException error) { throw new IllegalStateException(error); }
            return finish(client, host, gun);
        }
        return false;
    }

    private boolean finish(Minecraft client, IGun host, ItemStack gun) {
        for (var type : new AttachmentType[]{AttachmentType.MUZZLE, AttachmentType.GRIP, AttachmentType.SCOPE})
            if (host.getAttachment(gun, type).isEmpty()) throw new AssertionError("Lost attachment " + type);
        LogUtils.getLogger().info("TACZ_WARDROBE_PASS resume={} previewDraws={} handDraws={} afterReload={} parts=3 unique={}",
                resume, previews, handDraws, restored, second != null);
        client.stop();
        return true;
    }

    void frame(Minecraft client) {
        if (step != (resume ? 8 : 2) || previews < 10 || ticks < 68 || screenshot != null
                || !(client.screen instanceof GunAppearanceScreen)) return;
        screenshot = new CompletableFuture<>();
        Screenshot.takeScreenshot(client.getMainRenderTarget(), image -> {
            try (image) {
                // Verify the final composition too. A pass can draw the correct VBO into a
                // transparent target without ever making the amber fixture visible on screen.
                int width = image.getWidth(), height = image.getHeight(), amber = 0;
                for (int y = height / 3; y < height * 2 / 3; y++) {
                    for (int x = width * 2 / 5; x < width * 9 / 10; x++) {
                        int rgb = image.getPixel(x, y);
                        if ((rgb >> 16 & 255) > 220 && (rgb >> 8 & 255) > 95 && (rgb & 255) < 110) amber++;
                    }
                }
                if (amber < width * height / 400) throw new IllegalStateException("Invisible Mare-io body, amber=" + amber);
                LogUtils.getLogger().info("TACZ_WARDROBE_PIXELS amber={} frame={}x{}", amber, width, height);
                image.writeToFile(client.gameDirectory.toPath().resolve(resume ? "gun-resume.png" : "gun-wardrobe.png"));
                screenshot.complete(null);
            } catch (IOException | RuntimeException error) {
                screenshot.completeExceptionally(error);
            }
        });
    }

    private static String label(String id) {
        return Component.translatable("tacz_aic.selector." + id).getString();
    }

    private static boolean click(GunAppearanceScreen screen, String text) {
        for (var child : screen.children()) {
            if (child instanceof Button button && button.visible && button.active && text.equals(button.getMessage().getString())) {
                var event = new MouseButtonEvent(button.getX() + 10, button.getY() + 9, new MouseButtonInfo(0, 0));
                if (!screen.mouseClicked(event, false)) throw new AssertionError("Button missed");
                screen.mouseReleased(event);
                return true;
            }
        }
        return false;
    }
}
