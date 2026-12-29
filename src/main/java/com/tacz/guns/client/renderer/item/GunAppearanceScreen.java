package com.tacz.guns.client.renderer.item;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.client.gui.preview.GunPreviewRenderState;
import com.tacz.guns.client.gui.preview.GunPreviewRenderState.Appearance;
import com.tacz.guns.client.input.TaCZKeyCategory;
import com.tacz.guns.client.renderer.item.GunFinishLibrary.Finish;
import com.tacz.guns.client.renderer.item.GunFinishLibrary.Source;
import dev.engine_room.flywheel.api.skin.AppearanceList;
import dev.engine_room.flywheel.api.skin.AppearanceMenu;
import dev.engine_room.flywheel.api.skin.AppearanceMenu.Status;
import dev.engine_room.flywheel.api.skin.ClientAppearance;
import dev.engine_room.flywheel.api.skin.ItemSkinInstance;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static com.tacz.guns.client.renderer.item.LocalGunFinishes.ADAPTER;
import static com.tacz.guns.client.renderer.item.LocalGunFinishes.PREVIEW;

/** A view of one server-identified gun. Never mutates the held stack, its display ID or its attachments. */
@EventBusSubscriber(modid = "tacz_aic", value = Dist.CLIENT)
public final class GunAppearanceScreen extends Screen {
    private static final KeyMapping KEY = new KeyMapping("key.tacz_aic.finishes", InputConstants.Type.KEYSYM,
            InputConstants.UNKNOWN.getValue(), TaCZKeyCategory.TACZ);
    private static boolean requested;

    @SubscribeEvent
    public static void keys(RegisterKeyMappingsEvent event) { event.register(KEY); }

    @SubscribeEvent
    public static void commands(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("tacz_skins").executes(ctx -> {
            requested = true;
            return 1;
        }));
    }

    @SubscribeEvent
    public static void open(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        while (KEY.consumeClick()) if (mc.screen == null) requested = true;
        if (!requested) return;
        requested = false;
        if (mc.player == null || mc.level == null || mc.screen != null) return;
        var gun = mc.player.getMainHandItem();
        var content = ItemSkinInstance.content(ADAPTER, gun);
        if (content == null || mc.player.isSpectator()) {
            mc.player.sendSystemMessage(label("hold"));
            return;
        }
        mc.setScreen(new GunAppearanceScreen(gun, content, mc.player.getInventory().getSelectedSlot()));
    }

    private static Component label(String id, Object... args) {
        return Component.translatable("tacz_aic.selector." + id, args);
    }

    private final int slot;
    private final Identifier content;
    private final ClientAppearance dialog;
    private final List<Source> sources;
    private final Object generation = LocalGunFinishes.generation();
    private final long opened = System.nanoTime();
    private final int parts;
    private Identifier target;
    private AppearanceMenu.Reply menu;
    private Button localTab, serverTab, confirm;
    private AppearanceList list;
    private CompletableFuture<Finish> loading;
    private Finish candidate;
    private String error;
    private int localIndex, serverIndex;
    private boolean server, dragging, clearing, removed, live = true;
    private int left, right, top, bottom, panel, y0, y1;
    private float yaw, pitch, zoom;

    private GunAppearanceScreen(ItemStack held, Identifier gun, int slot) {
        super(label("title"));
        this.slot = slot;
        content = gun;
        target = ItemSkinInstance.target(held, ADAPTER, content);
        dialog = ClientAppearance.open(ADAPTER, content, target == null ? content : target, slot);
        sources = LocalGunFinishes.available(content);
        if (target != null) {
            String saved = LocalGunFinishes.active(target);
            for (int i = 0; i < sources.size(); i++)
                if (sources.get(i).id().equals(saved)) localIndex = i + 1;
            server = ItemSkins.hasServerBinding(target);
        }
        int count = 0;
        for (var type : AttachmentType.values())
            if (type != AttachmentType.NONE && !((IGun) held.getItem()).getAttachment(held, type).isEmpty()) count++;
        parts = count;
        home();
    }

    private void home() { yaw = -7; pitch = 11; zoom = 0.93f; }

    private Button button(Component title, int x, int y, int w, Runnable click) {
        return addRenderableWidget(Button.builder(title, b -> click.run()).bounds(x, y, w, 18).build());
    }

    @Override
    protected void init() {
        int span = Math.min(width - 20, 562);
        left = (width - span) / 2;
        right = left + span;
        top = Math.max(7, (height - 330) / 2);
        bottom = height - top;
        int listWidth = Math.clamp(span / 3, 102, 158);
        panel = left + listWidth + 13;
        y0 = top + 47;
        y1 = bottom - 47;
        int half = (listWidth - 3) / 2;
        localTab = button(label("local"), left, top + 24, half, () -> tab(false));
        serverTab = button(label("server"), left + listWidth - half, top + 24, half, () -> tab(true));
        list = new AppearanceList(font, left, top + 48, listWidth, bottom - top - 48, label("search"),
                this::addRenderableWidget, this::pick);
        button(Component.translatable("gui.done"), right - 60, top, 60, this::onClose);
        button(label("view"), panel, bottom - 18, 60, this::home);
        confirm = button(label("restore"), panel + 64, bottom - 18, right - panel - 64, this::commit);
        confirm.active = false;
        populate();
    }

    private void tab(boolean remote) {
        if (clearing) return;
        server = remote;
        if (remote && menu != null && menu.status() != Status.READY) dialog.refresh();
        populate();
        if (!remote && live) pick(localIndex);
        buttons();
    }

    private void populate() {
        if (server) {
            list.entries(menu == null ? List.of() : menu.labels(), serverIndex - 1);
        } else {
            var names = new ArrayList<String>();
            names.add(label("base").getString());
            for (var source : sources) names.add(source.name());
            list.entries(names, localIndex);
        }
    }

    private void pick(int index) {
        if (clearing) return;
        if (server) {
            serverIndex = index + 1;
        } else {
            if (index < 0 || index > sources.size()) return;
            localIndex = index;
            live = false;
            discard();
            error = null;
            if (index > 0) loading = LocalGunFinishes.read(sources.get(index - 1));
        }
        list.selected(index);
        buttons();
    }

    private void discard() {
        if (loading != null) loading.cancel(false);
        loading = null;
        if (candidate != null) LocalGunFinishes.install(PREVIEW, null);
        candidate = null;
    }

    private ItemStack held() {
        var player = Minecraft.getInstance().player;
        if (player == null || player.getInventory().getSelectedSlot() != slot
                || generation != LocalGunFinishes.generation()) return ItemStack.EMPTY;
        var stack = player.getMainHandItem();
        if (!content.equals(ItemSkinInstance.content(ADAPTER, stack))) return ItemStack.EMPTY;
        if (target != null && !target.equals(ItemSkinInstance.target(stack, ADAPTER, content))) return ItemStack.EMPTY;
        return stack;
    }

    private void buttons() {
        boolean ready = menu != null && menu.status() == Status.READY && target != null;
        boolean locked = menu != null && menu.status() == Status.LOCKED;
        boolean retry = menu != null && (menu.status() == Status.STALE || menu.status() == Status.UNAVAILABLE);
        localTab.active = !clearing && server;
        serverTab.active = !clearing && (!server || retry);
        confirm.active = !clearing && (server ? retry || ready && serverIndex > 0
                && serverIndex <= menu.labels().size() && serverIndex != menu.selected()
                : ready && loading == null && error == null && (localIndex == 0 || candidate != null));
        confirm.setMessage(label(locked ? "forced" : server ? retry ? "refresh" : "wear" : localIndex == 0 ? "restore" : "apply"));
    }

    private void commit() {
        if (!confirm.active || clearing || held().isEmpty() || menu == null || dialog.menu() != menu) return;
        if (menu.status() != Status.READY) {
            dialog.refresh();
        } else if (server) {
            dialog.choose(serverIndex);
        } else {
            clearing = true;
            dialog.choose(AppearanceMenu.CLEAR);
        }
        confirm.active = false;
    }

    private boolean update(ItemStack stack) {
        var latest = dialog.menu();
        if (latest != null && (latest.status() == Status.READY || latest.status() == Status.LOCKED)) {
            var actual = ItemSkinInstance.target(stack, ADAPTER, content);
            if (actual == null && target == null) return false; // Wait for the authoritative slot update.
            if (!latest.target().equals(actual)) {
                onClose();
                return false;
            }
            target = actual;
        }
        if (latest != menu) {
            menu = latest;
            if (latest != null) {
                serverIndex = latest.selected() > 0 ? latest.selected() : latest.labels().isEmpty() ? 0 : 1;
                if (clearing) {
                    clearing = false;
                    if (latest.status() == Status.READY && latest.selected() == 0) {
                        try {
                            LocalGunFinishes.confirm(target, localIndex == 0 ? null : sources.get(localIndex - 1), candidate);
                            onClose();
                            return false;
                        } catch (RuntimeException failure) {
                            LogUtils.getLogger().warn("Local gun finish could not be installed", failure);
                            error = "failed";
                        }
                    }
                }
            }
            if (server) populate();
        }
        if (loading != null && loading.isDone()) {
            try {
                var finish = loading.join();
                if (LocalGunFinishes.compatible(finish, stack)) {
                    LocalGunFinishes.install(PREVIEW, finish);
                    candidate = finish;
                } else error = "incompatible";
            } catch (RuntimeException failure) {
                LogUtils.getLogger().warn("Local gun preview failed", failure);
                error = "failed";
            } finally {
                loading = null;
            }
        }
        buttons();
        return true;
    }

    private String status() {
        if (menu == null) return label("waiting").getString();
        if (menu.status() == Status.LOCKED) return label("forced").getString();
        if (menu.status() == Status.STALE) return label("stale").getString();
        if (menu.status() == Status.UNAVAILABLE) return label("offline").getString();
        if (server) {
            if (menu.labels().isEmpty()) return label("empty").getString();
            return label(menu.selected() == serverIndex ? "equipped" : "offer",
                    menu.labels().get(serverIndex - 1).replace('_', ' ')).getString();
        }
        if (error != null) return label(error).getString();
        if (loading != null) return label("loading").getString();
        if (sources.isEmpty()) return label("path", content.getNamespace(), content.getPath()).getString();
        if (localIndex == 0) return label("base").getString();
        var selected = sources.get(localIndex - 1);
        return label(menu.selected() == 0 && selected.id().equals(LocalGunFinishes.active(target)) ? "equipped" : "preview",
                selected.name()).getString();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor gui, int mx, int my, float delta) {
        if (removed) return;
        ItemStack stack = held();
        if (stack.isEmpty()) {
            onClose();
            return;
        }
        if (!update(stack)) return;
        gui.fillGradient(0, 0, width, height, 0xf0121924, 0xf0090e17);
        int accent = server ? 0xff86d6cf : 0xffffbb6d;
        gui.fill(left, top + 3, left + 3, top + 15, accent);
        gui.text(font, title, left + 9, top + 5, 0xffffd397, false);
        gui.fill(left, top + 20, right, top + 21, 0xff445269);
        list.draw(gui);
        int w = right - panel, h = y1 - y0;
        String stats = label("spec", slot + 1, parts).getString();
        int start = right - font.width(stats);
        gui.text(font, AppearanceList.clip(font, stack.getHoverName().getString(), start - panel - 4),
                panel, top + 30, accent, false);
        gui.text(font, stats, start, top + 30, 0xffadbdd4, false);
        gui.fillGradient(panel, y0, right, y1, 0xff263649, 0xff162031);
        gui.outline(panel, y0, w, h, contains(mx, my) ? accent : 0xff445269);
        var route = server || live || menu != null && menu.status() == Status.LOCKED ? Appearance.EQUIPPED
                : candidate != null ? Appearance.CANDIDATE : Appearance.ORIGINAL;
        var state = new GunPreviewRenderState.WorkbenchItem(route);
        var mc = Minecraft.getInstance();
        mc.getItemModelResolver().updateForTopItem(state, stack, ItemDisplayContext.FIXED, mc.level, mc.player, 0);
        var rect = new ScreenRectangle(panel + 1, y0 + 1, w - 2, h - 2);
        float elapsed = Math.min(1, (System.nanoTime() - opened) / 450_000_000f);
        float ease = (1 - elapsed) * (1 - elapsed);
        gui.submitPictureInPictureRenderState(new GunPreviewRenderState(state, panel + 1, y0 + 1, right - 1, y1 - 1,
                Math.min(w * 0.51f, h * 0.79f) * zoom * (1 - 0.16f * ease),
                pitch, yaw - 26 * ease, 0, -h * 0.06f, rect));
        gui.centeredText(font, AppearanceList.clip(font, label("hint").getString(), w - 8),
                panel + w / 2, y1 - 14, 0xffb5c7da);
        gui.centeredText(font, AppearanceList.clip(font, status(), w - 4), panel + w / 2,
                y1 + 10, !server && error != null ? 0xffff9992 : accent);
        super.extractRenderState(gui, mx, my, delta);
    }

    private boolean contains(double x, double y) {
        return x >= panel && x < right && y >= y0 && y < y1;
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
        if (event.button() == 0 && contains(event.x(), event.y())) {
            dragging = true;
            return true;
        }
        return super.mouseClicked(event, twice);
    }

    @Override public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (!dragging || event.button() != 0) return super.mouseDragged(event, dx, dy);
        yaw = (yaw + (float) dx) % 360;
        pitch = Math.clamp(pitch + (float) dy, -89f, 89f);
        return true;
    }

    @Override public boolean mouseReleased(MouseButtonEvent event) {
        dragging = false;
        return super.mouseReleased(event);
    }

    @Override public boolean mouseScrolled(double x, double y, double sx, double sy) {
        if (contains(x, y)) {
            zoom = Math.clamp(zoom + (float) sy * 0.1f, 0.45f, 2.6f);
            return true;
        }
        return list.scroll(x, y, sy) || super.mouseScrolled(x, y, sx, sy);
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void removed() {
        removed = true;
        dialog.close();
        menu = null;
        discard();
        super.removed();
    }
}
