package com.tacz.guns.client.renderer.item;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.gui.preview.GunPreviewRenderState.Appearance;
import dev.engine_room.flywheel.api.skin.SkinTextures;
import java.util.HashMap;
import java.util.Map;
import cn.sh1rocu.tacz.compat.meshloader.render.ShaderMesh;
import dev.engine_room.flywheel.api.asset.RenderAssets;
import dev.engine_room.flywheel.api.skin.SkinAsset;
import dev.engine_room.flywheel.backend.item.RigidPartMesh;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.IdentityHashMap;

/** Single resolution order across hands, GUI and world. A live server binding always wins. */
public final class ItemSkins {
    private static boolean enabled;

    private ItemSkins() {}

    public static void setup() {
        Bridge.register();
        enabled = true;
    }

    /**
     * Resolve the same target for the hand, world, material and GUI. A marked gun keeps its exact
     * key even before authorization or after revocation. Never retry a missed lookup by gun id.
     * Returns null for non-guns. Content IDs remain usable before client setup.
     */
    @Nullable
    public static Identifier displayKey(ItemStack stack) {
        if (!(stack.getItem() instanceof IGun gun)) return null;
        Identifier content = gun.getGunId(stack);
        return enabled ? Bridge.target(stack, content) : content;
    }

    static void identity(ItemStackRenderState state, ItemStack stack) {
        if (!enabled) return;
        Identifier key = displayKey(stack);
        if (key != null) Bridge.identity(state, key);
    }

    static Identifier texture(ItemStack stack, Identifier fallback, boolean icon) {
        if (!enabled) return fallback;
        Identifier key = displayKey(stack);
        return key == null ? fallback : Bridge.texture(key, fallback, icon);
    }

    @Nullable
    static WorkbenchMaterial<Identifier> preview(ItemStack stack, Appearance appearance) {
        if (!enabled || appearance == Appearance.ORIGINAL) return null;
        Identifier key = appearance == Appearance.CANDIDATE ? LocalGunFinishes.PREVIEW : displayKey(stack);
        return key == null ? null : Bridge.preview(key);
    }

    static Identifier previewTexture(WorkbenchMaterial<Identifier> preview, ItemStack stack, Identifier host) {
        if (!enabled) return host;
        Identifier key = preview.target().equals(LocalGunFinishes.PREVIEW) ? preview.target() : displayKey(stack);
        return key == null ? host : Bridge.previewTexture(preview, key, host);
    }

    @Nullable
    static Identifier previewModel(WorkbenchMaterial<Identifier> preview, ItemStack stack) {
        if (!enabled || !preview.replacementMesh()) return null;
        Identifier key = preview.target().equals(LocalGunFinishes.PREVIEW) ? preview.target() : displayKey(stack);
        return key != null && Bridge.matchesModel(preview, key) ? key : null;
    }

    public static boolean worldContext(ItemDisplayContext context) {
        return enabled && (context == ItemDisplayContext.GROUND
                || context == ItemDisplayContext.THIRD_PERSON_LEFT_HAND
                || context == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND);
    }

    public static long revision(Identifier id) {
        return enabled ? Bridge.revision(id) : 0;
    }

    public static Identifier modelKey(ItemStack stack) {
        if (!enabled) return null;
        Identifier key = displayKey(stack);
        return model(key) != null ? key : null;
    }

    public static DisplayModel model(Identifier id) {
        if (!enabled || id == null) return null;
        return Bridge.server(id) ? Bridge.MODELS.get(id) : LOCAL_MODELS.get(id);
    }

    static final SkinTextures LOCAL_TEXTURES = new SkinTextures();
    static final Map<Identifier, DisplayModel> LOCAL_MODELS = new HashMap<>();

    public static boolean hasServerBinding(Identifier key) {
        return enabled && key != null && Bridge.server(key);
    }

    public static void invalidateMeshes() {
        LOCAL_MODELS.values().forEach(DisplayModel::releaseMeshes);
        if (enabled) Bridge.MODELS.values().forEach(DisplayModel::releaseMeshes);
    }

    /** Invoked when the last queued use of the corresponding TaCZ buffer has expired. */
    public static void releaseBatch(Object batch) {
        LOCAL_MODELS.values().forEach(model -> model.release(batch));
        if (enabled) Bridge.MODELS.values().forEach(model -> model.release(batch));
    }

    public static final class DisplayModel implements AutoCloseable {
        // Render thread only. The receiver canonicalizes identical assets within one connection.
        // A batch fixes the host's part order, vertex format and baked light levels.
        private record Layout(SkinAsset asset, Object batch) {
            @Override public int hashCode() {
                return 31 * System.identityHashCode(asset) + System.identityHashCode(batch);
            }

            @Override public boolean equals(Object other) {
                return other instanceof Layout key && key.asset == asset && key.batch == batch;
            }
        }

        private static final RenderAssets<Layout, AutoCloseable> RESIDENT =
                new RenderAssets<>(128L << 20, DisplayModel::destroy);

        private static void destroy(AutoCloseable mesh) {
            try {
                mesh.close();
            } catch (Exception failure) {
                com.mojang.logging.LogUtils.getLogger().warn("Could not release TaCZ replacement mesh", failure);
            }
        }

        public final SkinAsset asset;
        public final Identifier texture;
        private final IdentityHashMap<Object, RenderAssets<Layout, AutoCloseable>.Instance<Void>> leases =
                new IdentityHashMap<>();
        private RigidPartMesh mesh; // Last hand mesh, borrowed until its batch or target expires.
        private boolean closed;

        DisplayModel(SkinAsset asset, Identifier texture) {
            this.asset = asset;
            this.texture = texture;
        }

        public RigidPartMesh prepare(Object batch, String[] names, int[] lights) {
            return resolve(batch, names, lights, Use.HAND, null);
        }

        public RigidPartMesh prepareWorld(Object batch, String[] names, int[] lights, Identifier key) {
            return resolve(batch, names, lights, Use.WORLD, key);
        }

        public RigidPartMesh preparePreview(Object batch, String[] names, int[] lights) {
            return resolve(batch, names, lights, Use.PREVIEW, null);
        }

        private enum Use { HAND, WORLD, PREVIEW }

        private RigidPartMesh resolve(Object batch, String[] names, int[] lights, Use use, @Nullable Identifier worldKey) {
            return (RigidPartMesh) acquire(batch, names, lights, use, worldKey, null);
        }

        /** Shader layouts are distinct from rigid batches, but use the same lease and memory budget. */
        @Nullable
        public ShaderMesh prepareShader(Object layout, String[] names, int[] lights, VertexFormat format,
                                        Identifier key, boolean world) {
            return (ShaderMesh) acquire(layout, names, lights, world ? Use.WORLD : Use.HAND, key, format);
        }

        @Nullable
        private AutoCloseable acquire(Object batch, String[] names, int[] lights, Use use,
                                      @Nullable Identifier worldKey, @Nullable VertexFormat format) {
            if (closed) return null;
            var lease = leases.get(batch);
            boolean uploaded = false;
            if (lease == null && !leases.containsKey(batch)) {
                var layout = new Layout(asset, batch);
                long bytes = (long) asset.vertexCount()
                        * (format == null ? DefaultVertexFormat.ENTITY : format).getVertexSize();
                // Only cache an incompatible layout. Budget exhaustion is temporary.
                if (RESIDENT.find(layout) == null && !RESIDENT.fits(bytes)) return null;
                lease = RESIDENT.acquire(layout, bytes, () ->
                        format == null ? bake(names, lights) : ShaderMesh.bake(asset, names, lights, format));
                leases.put(batch, lease);
                uploaded = lease != null && lease.uploaded();
            }
            if (lease == null) return null;
            var selected = lease.gpu();
            var observer = cn.sh1rocu.tacz.compat.meshloader.render.PolyMeshGpuRenderer.observer;
            if (selected instanceof ShaderMesh shader) {
                if (uploaded && observer != null) observer.shaderUploaded(worldKey, use == Use.WORLD,
                        shader.buffer(), asset.vertexCount(), format.getVertexSize());
                return shader;
            }
            var result = (RigidPartMesh) selected;
            if (use == Use.HAND) mesh = result;
            if (uploaded && observer != null) {
                if (use == Use.HAND) observer.uploaded(true, result.vertexCount());
                else if (use == Use.WORLD) observer.worldUploaded(worldKey, result.vertexBuffer(), result.vertexCount());
            }
            return result;
        }

        private RigidPartMesh bake(String[] names, int[] lights) {
            if (names.length != asset.partCount() || lights.length != names.length) return null;
            int[] sizes = new int[names.length];
            int total = 0;
            for (int i = 0; i < names.length; i++) {
                var part = asset.part(names[i]);
                if (part == null) return null;
                sizes[i] = part.vertexCount();
                total += sizes[i];
            }
            if (total != asset.vertexCount()) return null;
            return new RigidPartMesh(sizes, (slot, builder) ->
                    asset.part(names[slot]).write((x, y, z, u, v) -> builder.addVertex(x, y, z)
                            .setColor(255, 255, 255, 255).setUv(u, v)
                            .setOverlay(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY)
                            .setLight(lights[slot]).setNormal(0, 0, -1)));
        }

        private void release(Object batch) {
            drop(batch, leases.remove(batch));
        }

        private void drop(Object batch, @Nullable RenderAssets<Layout, AutoCloseable>.Instance<Void> lease) {
            if (lease == null) return;
            if (mesh == lease.gpu()) mesh = null;
            lease.close();
        }

        private void releaseMeshes() {
            leases.forEach(this::drop);
            leases.clear();
        }

        @Override
        public void close() {
            closed = true;
            releaseMeshes();
        }
    }

    private static final class Bridge implements dev.engine_room.flywheel.api.skin.ClientSkins.Receiver {
        private static final Identifier ADAPTER = Identifier.fromNamespaceAndPath("tacz", "display");

        @Override public boolean supportsItemMaterials() { return true; }

        static Identifier target(ItemStack stack, Identifier content) {
            Identifier marked = dev.engine_room.flywheel.api.skin.ItemSkinInstance.target(stack, ADAPTER, content);
            if (marked != null) LocalGunFinishes.observe(marked, content, stack);
            return marked == null ? content : marked;
        }

        static final java.util.Map<Identifier, DisplayModel> MODELS = new java.util.HashMap<>();

        @Override
        public void replace(dev.engine_room.flywheel.api.skin.SkinUpdate update) {
            var old = MODELS.remove(update.target());
            try {
                TEXTURES.replace(update);
            } finally {
                if (old != null) old.close();
            }
        }

        @Override
        public void replaceModel(dev.engine_room.flywheel.api.skin.SkinUpdate update,
                                 dev.engine_room.flywheel.api.skin.SkinAsset asset) {
            TEXTURES.installItem(update, asset);
            var texture = TEXTURES.get(update.target()).base();
            var old = MODELS.get(update.target());
            if (old != null && !old.closed && old.asset == asset && old.texture == texture) return;
            MODELS.put(update.target(), new DisplayModel(asset, texture));
            if (old != null) old.close();
        }

        @Override
        public void disconnect() {
            try {
                MODELS.values().forEach(DisplayModel::close);
            } finally {
                MODELS.clear();
                LocalGunFinishes.disconnect();
                DisplayModel.RESIDENT.invalidate(false);
                TEXTURES.disconnect();
            }
        }

        static final dev.engine_room.flywheel.api.skin.SkinTextures TEXTURES =
                new dev.engine_room.flywheel.api.skin.SkinTextures();

        static void register() {
            // Link the companion resource API before negotiating the session channel.
            DisplayModel.RESIDENT.bytes();
            dev.engine_room.flywheel.api.skin.ClientSkins.register(ADAPTER, new Bridge());
        }

        static boolean server(Identifier key) {
            return TEXTURES.get(key) != null;
        }

        static SkinTextures.Binding binding(Identifier key) {
            var live = TEXTURES.get(key);
            return live == null ? LOCAL_TEXTURES.get(key) : live;
        }

        static void identity(ItemStackRenderState state, Identifier id) {
            var binding = binding(id);
            if (binding != null) state.appendModelIdentityElement(binding.iconIdentity());
        }

        @Nullable
        static WorkbenchMaterial<Identifier> preview(Identifier key) {
            var binding = binding(key);
            return binding == null ? null : WorkbenchMaterial.capture(key, binding.iconIdentity(), model(key) != null);
        }

        static Identifier previewTexture(WorkbenchMaterial<Identifier> preview, Identifier key, Identifier host) {
            var binding = binding(key);
            return binding == null ? host : preview.resolve(key, binding.iconIdentity(), model(key) != null, binding.base(), host);
        }

        static boolean matchesModel(WorkbenchMaterial<Identifier> preview, Identifier key) {
            var binding = binding(key);
            return binding != null && preview.matches(key, binding.iconIdentity(), model(key) != null);
        }

        static Identifier texture(Identifier id, Identifier fallback, boolean icon) {
            var binding = binding(id);
            if (binding == null || (!icon && model(id) != null)
                    || (icon && !server(id) && binding.icon() == binding.base())) return fallback;
            return icon ? binding.icon() : binding.base();
        }

        static long revision(Identifier id) {
            var binding = binding(id);
            return binding == null ? 0 : binding.revision();
        }
    }
}
