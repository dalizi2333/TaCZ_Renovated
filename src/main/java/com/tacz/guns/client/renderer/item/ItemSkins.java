package com.tacz.guns.client.renderer.item;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.compat.meshloader.render.ShaderMesh;
import dev.engine_room.flywheel.api.skin.SkinAsset;
import dev.engine_room.flywheel.backend.item.RigidPartMesh;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;

import javax.annotation.Nullable;
import java.util.IdentityHashMap;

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

    /**
     * Resolve the same target for the hand, world, material and GUI. A marked gun keeps its exact
     * key even before authorization or after revocation. Never retry a missed lookup by gun id.
     * Returns null for non-guns. Content ids remain usable without the optional adapter.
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
    static WorkbenchMaterial<Identifier> preview(ItemStack stack) {
        if (!enabled) return null;
        Identifier key = displayKey(stack);
        return key == null ? null : Bridge.preview(key);
    }

    static Identifier previewTexture(WorkbenchMaterial<Identifier> preview, ItemStack stack, Identifier host) {
        if (!enabled) return host;
        Identifier key = displayKey(stack);
        return key == null ? host : Bridge.previewTexture(preview, key, host);
    }

    @Nullable
    static Identifier previewModel(WorkbenchMaterial<Identifier> preview, ItemStack stack) {
        if (!enabled || !preview.replacementMesh()) return null;
        Identifier key = displayKey(stack);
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
        return key != null && Bridge.MODELS.containsKey(key) ? key : null;
    }

    public static DisplayModel model(Identifier id) {
        return enabled && id != null ? Bridge.MODELS.get(id) : null;
    }

    public static void invalidateMeshes() {
        if (enabled) Bridge.MODELS.values().forEach(DisplayModel::releaseMeshes);
    }

    /** Invoked when the last queued use of the corresponding TaCZ buffer has expired. */
    public static void releaseBatch(Object batch) {
        if (enabled) Bridge.MODELS.values().forEach(model -> model.release(batch));
    }

    public static final class DisplayModel implements AutoCloseable {
        // Render thread only. The receiver canonicalizes identical assets within one connection.
        // A batch fixes the host's part order, vertex format and baked light levels.
        private static final IdentityHashMap<SkinAsset, IdentityHashMap<Object, Resident>> SHARED = new IdentityHashMap<>();
        private static final long MAX_VERTEX_BYTES = 128L << 20;
        private static long vertexBytes;

        private static final class Resident {
            final AutoCloseable mesh;
            final long bytes;
            int users;

            Resident(AutoCloseable mesh, long bytes) {
                this.mesh = mesh;
                this.bytes = bytes;
            }
        }

        public final SkinAsset asset;
        public final Identifier texture;
        private final IdentityHashMap<Object, Resident> leases = new IdentityHashMap<>();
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
            Resident resident = leases.get(batch);
            boolean uploaded = false;
            if (resident == null && !leases.containsKey(batch)) {
                var batches = SHARED.get(asset);
                resident = batches == null ? null : batches.get(batch);
                if (resident == null) {
                    long bytes = (long) asset.vertexCount() * (format == null ? DefaultVertexFormat.ENTITY : format).getVertexSize();
                    // Budget misses must remain retryable, including after a different target is revoked.
                    if (bytes > MAX_VERTEX_BYTES - vertexBytes) return null;
                    AutoCloseable baked = format == null ? bake(names, lights) : ShaderMesh.bake(asset, names, lights, format);
                    if (baked == null) {
                        leases.put(batch, null); // This host layout can never match this asset.
                        return null;
                    }
                    resident = new Resident(baked, bytes);
                    SHARED.computeIfAbsent(asset, ignored -> new IdentityHashMap<>()).put(batch, resident);
                    vertexBytes += bytes;
                    uploaded = true;
                }
                resident.users++;
                leases.put(batch, resident);
            }
            if (resident == null) return null;
            var observer = com.tacz.guns.compat.meshloader.render.PolyMeshGpuRenderer.observer;
            if (resident.mesh instanceof ShaderMesh shader) {
                if (uploaded && observer != null) observer.shaderUploaded(worldKey, use == Use.WORLD,
                        shader.buffer(), asset.vertexCount(), format.getVertexSize());
                return shader;
            }
            var result = (RigidPartMesh) resident.mesh;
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

        private void drop(Object batch, @Nullable Resident resident) {
            if (resident == null) return;
            if (mesh == resident.mesh) mesh = null;
            if (--resident.users != 0) return;
            var batches = SHARED.get(asset);
            batches.remove(batch);
            if (batches.isEmpty()) SHARED.remove(asset);
            vertexBytes -= resident.bytes;
            try {
                resident.mesh.close();
            } catch (Exception error) {
                // Continue releasing the other host batches even after a driver error.
                com.mojang.logging.LogUtils.getLogger().warn("Could not release TaCZ replacement mesh", error);
            }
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

        // Link the optional API at setup, before registering the receiver. An older Flywheel
        // lacking this method must not fail later in a render callback.
        @FunctionalInterface
        private interface InstanceTarget {
            @Nullable Identifier resolve(ItemStack stack, Identifier adapter, Identifier content);
        }

        private static final InstanceTarget INSTANCE = dev.engine_room.flywheel.api.skin.ItemSkinInstance::target;

        // Keep FWS1 working with earlier Flywheel builds. Probe the new method once at registration.
        private static final boolean MATERIALS = supportsMaterials();

        private static boolean supportsMaterials() {
            try {
                dev.engine_room.flywheel.api.skin.SkinTextures.class.getDeclaredMethod("installItem",
                        dev.engine_room.flywheel.api.skin.SkinUpdate.class, SkinAsset.class);
                return true;
            } catch (NoSuchMethodException ignored) {
                return false;
            }
        }

        @Override public boolean supportsItemMaterials() { return MATERIALS; }

        static Identifier target(ItemStack stack, Identifier content) {
            Identifier marked = INSTANCE.resolve(stack, ADAPTER, content);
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
            if (MATERIALS) TEXTURES.installItem(update, asset);
            else TEXTURES.replace(update);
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
                TEXTURES.disconnect();
            }
        }

        static final dev.engine_room.flywheel.api.skin.SkinTextures TEXTURES =
                new dev.engine_room.flywheel.api.skin.SkinTextures();

        static void register() {
            dev.engine_room.flywheel.api.skin.ClientSkins.register(ADAPTER, new Bridge());
        }

        static void identity(ItemStackRenderState state, Identifier id) {
            var binding = TEXTURES.get(id);
            if (binding != null) state.appendModelIdentityElement(binding.iconIdentity());
        }

        @Nullable
        static WorkbenchMaterial<Identifier> preview(Identifier key) {
            var binding = TEXTURES.get(key);
            return binding == null ? null : WorkbenchMaterial.capture(key, binding.iconIdentity(), MODELS.containsKey(key));
        }

        static Identifier previewTexture(WorkbenchMaterial<Identifier> preview, Identifier key, Identifier host) {
            var binding = TEXTURES.get(key);
            return binding == null ? host : preview.resolve(key, binding.iconIdentity(), MODELS.containsKey(key), binding.base(), host);
        }

        static boolean matchesModel(WorkbenchMaterial<Identifier> preview, Identifier key) {
            var binding = TEXTURES.get(key);
            return binding != null && preview.matches(key, binding.iconIdentity(), MODELS.containsKey(key));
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
