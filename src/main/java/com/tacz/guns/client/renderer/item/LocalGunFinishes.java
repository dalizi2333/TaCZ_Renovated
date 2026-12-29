package com.tacz.guns.client.renderer.item;

import cn.sh1rocu.tacz.compat.meshloader.model.TaczPolyMeshGunModel;
import com.mojang.logging.LogUtils;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.client.renderer.item.GunFinishLibrary.Finish;
import com.tacz.guns.client.renderer.item.GunFinishLibrary.Source;
import dev.engine_room.flywheel.api.skin.ItemSkinInstance;
import dev.engine_room.flywheel.api.skin.SkinUpdate;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Client-thread ownership, with file reads and decoding on bounded workers. No receive/persist bridge. */
public final class LocalGunFinishes {
    static final Identifier ADAPTER = Identifier.fromNamespaceAndPath("tacz", "display");
    static final Identifier PREVIEW = Identifier.fromNamespaceAndPath("tacz_aic", "preview/" + UUID.randomUUID());
    private static final Executor READERS = Executors.newFixedThreadPool(2, Thread.ofVirtual().name("TaCZ local appearance ", 0).factory());
    private static volatile CompletableFuture<Void> writes = CompletableFuture.completedFuture(null);
    private static GunFinishLibrary.Index index = new GunFinishLibrary.Index(Map.of(), Map.of());
    private static final Map<Identifier, String> remembered = new HashMap<>();
    private static final Set<Identifier> attempted = new HashSet<>();
    private static final Map<Identifier, CompletableFuture<Finish>> restoring = new HashMap<>();
    private static long revision;
    private static volatile long changes;

    public static PreparableReloadListener reload() {
        return (state, worker, barrier, game) -> {
            long start = changes;
            return writes.handleAsync((ignored, failure) -> GunFinishLibrary.scan(state.resourceManager()), worker)
                    .thenCompose(barrier::wait).thenAcceptAsync(next -> {
                        disconnect();
                        index = next;
                        if (start == changes) {
                            remembered.clear();
                            next.choices().forEach((id, path) -> remembered.put(ItemSkinInstance.key(id), path));
                        }
                    }, game);
        };
    }

    static List<Source> available(Identifier gun) { return index.forGun(gun); }
    static Object generation() { return index; }
    static String active(Identifier target) { return remembered.get(target); }

    static CompletableFuture<Finish> read(Source source) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return source.load();
            } catch (IOException error) {
                throw new UncheckedIOException(error);
            }
        }, READERS);
    }

    // Called only for a marked stack. No reparse, filesystem call or GPU upload during extraction.
    static void observe(Identifier target, Identifier gun, ItemStack stack) {
        if (remembered.isEmpty() || attempted.contains(target) || restoring.size() >= 4) return;
        String choice = remembered.get(target);
        if (choice == null || !Minecraft.getInstance().isSameThread() || ItemSkins.hasServerBinding(target)) return;
        var source = index.sources().get(choice);
        if (source == null || !source.gun().equals(gun.toString())) return;
        attempted.add(target);
        var copy = stack.copy();
        var load = read(source);
        restoring.put(target, load);
        load.whenCompleteAsync((finish, error) -> {
            if (!restoring.remove(target, load)) return;
            if (error != null || !compatible(finish, copy)) {
                LogUtils.getLogger().warn("Cannot restore compatible TaCZ finish {}", choice, error);
                return;
            }
            try {
                install(target, finish);
            } catch (RuntimeException invalid) {
                LogUtils.getLogger().warn("Cannot install TaCZ local finish {}", choice, invalid);
            }
        }, Minecraft.getInstance());
    }

    static boolean compatible(Finish finish, ItemStack stack) {
        var display = TimelessAPI.getGunDisplay(stack).orElse(null);
        if (display == null) return false;
        if (finish.model() == null) return true;
        return display.getGunModel() instanceof TaczPolyMeshGunModel model && model.acceptsAppearance(finish.model());
    }

    /** Share the candidate's immutable material and transfer its VBO lease on confirmation. */
    static void install(Identifier target, @Nullable Finish finish) {
        var update = new SkinUpdate(ADAPTER, target, (1L << 61) + ++revision,
                finish == null ? null : finish.base(), finish == null ? null : finish.icon());
        if (finish == null || finish.model() == null) {
            ItemSkins.LOCAL_TEXTURES.replace(update);
            var old = ItemSkins.LOCAL_MODELS.remove(target);
            if (old != null) old.close();
            return;
        }
        ItemSkins.LOCAL_TEXTURES.installItem(update, finish.model());
        var texture = ItemSkins.LOCAL_TEXTURES.get(target).base();
        var candidate = ItemSkins.LOCAL_MODELS.get(PREVIEW);
        var model = !target.equals(PREVIEW) && candidate != null && candidate.asset == finish.model()
                && texture.equals(candidate.texture) ? ItemSkins.LOCAL_MODELS.remove(PREVIEW)
                : new ItemSkins.DisplayModel(finish.model(), texture);
        var old = ItemSkins.LOCAL_MODELS.put(target, model);
        if (old != null) old.close();
    }

    static void confirm(Identifier target, @Nullable Source source, @Nullable Finish finish) {
        if ((source == null) != (finish == null) || source != null && index.sources().get(source.id()) != source)
            throw new IllegalStateException("Stale gun finish selection");
        var id = instance(target);
        if (!ItemSkinInstance.key(id).equals(target)) throw new IllegalArgumentException("Missing gun instance");
        restoring.remove(target);
        install(target, finish);
        if (source == null) {
            attempted.remove(target);
            if (remembered.remove(target) == null) return;
        } else {
            attempted.add(target);
            if (source.id().equals(remembered.put(target, source.id()))) return;
        }
        var snapshot = new HashMap<UUID, String>();
        remembered.forEach((key, path) -> snapshot.put(instance(key), path));
        changes++;
        writes = writes.handleAsync((ignored, previous) -> {
            try {
                GunFinishLibrary.save(GunFinishLibrary.root(), snapshot);
            } catch (IOException error) {
                LogUtils.getLogger().warn("Could not save local TaCZ finish preference", error);
                var client = Minecraft.getInstance();
                client.execute(() -> client.gui.setOverlayMessage(Component.translatable("tacz_aic.selector.write_failed"), false));
            }
            return null;
        }, Thread::startVirtualThread);
    }

    private static UUID instance(Identifier target) {
        return UUID.fromString(target.getPath().substring("instance/".length()));
    }

    static void disconnect() {
        restoring.clear();
        attempted.clear();
        ItemSkins.LOCAL_MODELS.values().forEach(ItemSkins.DisplayModel::close);
        ItemSkins.LOCAL_MODELS.clear();
        ItemSkins.LOCAL_TEXTURES.disconnect();
    }

    private LocalGunFinishes() {}
}
