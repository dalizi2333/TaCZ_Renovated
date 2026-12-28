package com.tacz.guns.client.renderer.item;

import com.tacz.guns.api.item.IGun;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;

/** Keep all Flywheel descriptors behind an optional class boundary. */
public final class ItemSkins {
    private static boolean enabled;

    private ItemSkins() {}

    public static void setup() {
        if (!ModList.get().isLoaded("flywheel")) return;
        try {
            Bridge.register();
            enabled = true;
        } catch (LinkageError unsupported) {
            com.mojang.logging.LogUtils.getLogger().info("Flywheel session skins unavailable on this version");
        }
    }

    static void identity(ItemStackRenderState state, Identifier id) {
        if (enabled) Bridge.identity(state, id);
    }

    static Identifier texture(ItemStack stack, Identifier fallback, boolean icon) {
        if (!enabled || !(stack.getItem() instanceof IGun item)) return fallback;
        return Bridge.texture(item.getGunId(stack), fallback, icon);
    }

    public static long revision(Identifier id) {
        return enabled ? Bridge.revision(id) : 0;
    }

    public static Identifier modelKey(ItemStack stack) {
        if (!enabled || !(stack.getItem() instanceof IGun item)) return null;
        Identifier id = item.getGunId(stack);
        return Bridge.MODELS.containsKey(id) ? id : null;
    }

    public static DisplayModel model(Identifier id) {
        return enabled && id != null ? Bridge.MODELS.get(id) : null;
    }

    public static void invalidateMeshes() {
        if (enabled) Bridge.MODELS.values().forEach(DisplayModel::close);
    }

    public static final class DisplayModel implements AutoCloseable {
        public final dev.engine_room.flywheel.api.skin.SkinAsset asset;
        public final Identifier texture;
        private dev.engine_room.flywheel.backend.item.RigidPartMesh mesh;
        private Object owner;

        DisplayModel(dev.engine_room.flywheel.api.skin.SkinAsset asset, Identifier texture) {
            this.asset = asset;
            this.texture = texture;
        }

        public dev.engine_room.flywheel.backend.item.RigidPartMesh prepare(Object batch, String[] names, int[] lights) {
            if (batch == owner) return mesh;
            close();
            owner = batch;
            if (names.length != asset.partCount()) return null;
            int[] sizes = new int[names.length];
            for (int i = 0; i < names.length; i++) {
                var part = asset.part(names[i]);
                if (part == null) return null;
                sizes[i] = part.vertexCount();
            }
            mesh = new dev.engine_room.flywheel.backend.item.RigidPartMesh(sizes, (slot, builder) ->
                    asset.part(names[slot]).write((x, y, z, u, v) -> builder.addVertex(x, y, z)
                            .setColor(255, 255, 255, 255).setUv(u, v)
                            .setOverlay(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY)
                            .setLight(lights[slot]).setNormal(0, 0, -1)));
            var observer = com.tacz.guns.compat.meshloader.render.PolyMeshGpuRenderer.observer;
            if (observer != null) observer.uploaded(true, mesh.vertexCount());
            return mesh;
        }

        @Override
        public void close() {
            if (mesh != null) mesh.close();
            owner = null;
            mesh = null;
        }
    }

    private static final class Bridge implements dev.engine_room.flywheel.api.skin.ClientSkins.Receiver {
        static final java.util.Map<Identifier, DisplayModel> MODELS = new java.util.HashMap<>();

        @Override
        public void replace(dev.engine_room.flywheel.api.skin.SkinUpdate update) {
            TEXTURES.replace(update);
            var old = MODELS.remove(update.target());
            if (old != null) old.close();
        }

        @Override
        public void replaceModel(dev.engine_room.flywheel.api.skin.SkinUpdate update,
                                 dev.engine_room.flywheel.api.skin.SkinAsset asset) {
            TEXTURES.replace(update);
            var old = MODELS.put(update.target(), new DisplayModel(asset, TEXTURES.get(update.target()).base()));
            if (old != null) old.close();
        }

        @Override
        public void disconnect() {
            MODELS.values().forEach(DisplayModel::close);
            MODELS.clear();
            TEXTURES.disconnect();
        }

        static final dev.engine_room.flywheel.api.skin.SkinTextures TEXTURES =
                new dev.engine_room.flywheel.api.skin.SkinTextures();

        static void register() {
            dev.engine_room.flywheel.api.skin.ClientSkins.register(
                    Identifier.fromNamespaceAndPath("tacz", "display"), new Bridge());
        }

        static void identity(ItemStackRenderState state, Identifier id) {
            var binding = TEXTURES.get(id);
            if (binding != null) state.appendModelIdentityElement(binding.iconIdentity());
        }

        static Identifier texture(Identifier id, Identifier fallback, boolean icon) {
            var binding = TEXTURES.get(id);
            if (binding == null || (!icon && MODELS.containsKey(id))) return fallback;
            return icon ? binding.icon() : binding.base();
        }

        static long revision(Identifier id) {
            var binding = TEXTURES.get(id);
            return binding == null ? 0 : binding.revision();
        }
    }
}
