package cn.sh1rocu.tacz.compat.meshloader.render;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import cn.sh1rocu.tacz.compat.meshloader.config.PolyRenderPolicy;
import com.tacz.guns.client.renderer.item.ItemSkins;
import com.tacz.guns.client.render.scope.ScopeDepthCopyState;
import com.tacz.guns.client.render.scope.ScopePipRenderState;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import cn.sh1rocu.tacz.compat.meshloader.core.PolyMesh;
import cn.sh1rocu.tacz.compat.meshloader.core.PolyMeshModel;
import cn.sh1rocu.tacz.compat.meshloader.render.PolyMeshGpuRenderer.BakedBone;
import cn.sh1rocu.tacz.compat.meshloader.render.PolyMeshGpuRenderer.DrawEntry;
import dev.engine_room.flywheel.api.asset.RenderAssets;
import dev.engine_room.flywheel.backend.item.RigidPartMesh;
import dev.engine_room.flywheel.lib.internal.FlwLibLink;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.function.BiPredicate;

/** Optional companion backend. Only loaded on a matching client with Flywheel. */
final class FlywheelParts implements PolyMeshGpuRenderer.HandBatch {
    private static final Logger LOG = LoggerFactory.getLogger("TaCZ Flywheel");
    private static final Vector4f WHITE = new Vector4f(1);
    private static final Vector3f ZERO = new Vector3f();
    private static final Matrix4f IDENTITY = new Matrix4f();
    // A hand and world group may share only the exact same ordered columns and baked light.
    // No CPU columns, model or matrix stack are owned by the static upload key.
    private record Part(List<Object> columns, int light) {}
    private static final RenderAssets<List<Part>, RigidPartMesh> LOCAL =
            new RenderAssets<>(128L << 20, RigidPartMesh::close);

    private final RenderAssets<List<Part>, RigidPartMesh>.Instance<Void> lease;
    private final RigidPartMesh mesh;
    private final Matrix4fc[] matrices;
    private boolean unavailable;
    private final Object binding = new Object();
    private final String[] names;
    private final int[] lights;

    private FlywheelParts(RenderAssets<List<Part>, RigidPartMesh>.Instance<Void> lease, String[] names, int[] lights) {
        this.lease = lease;
        this.names = names;
        this.lights = lights;
        this.mesh = lease.gpu();
        matrices = new Matrix4fc[names.length];
    }

    static FlywheelParts bake(PolyMeshModel model, int light, Map<String, BakedBone> output, boolean world) {
        var sources = model.getMeshMap();
        if (sources.size() < 2) return null;
        // Preserve traversal order, including ties in depth. Hash map iteration order is unrelated.
        var order = new ArrayList<String>();
        model.visitBones(new PoseStack(), true, (name, pose) -> {
            if (sources.containsKey(name) && !model.isTranslucentBone(name)) order.add(name);
            return true;
        });
        int count = order.size();
        long expected = sources.keySet().stream().filter(name -> !model.isTranslucentBone(name)).count();
        if (count < 2 || count > RigidPartMesh.MAX_PARTS || count != expected
                || order.stream().distinct().count() != count || !RigidPartMesh.supported()) return null;

        int[] sizes = new int[count];
        int[] lights = new int[count];
        var layout = new ArrayList<Part>(count);
        long vertices = 0;
        for (int i = 0; i < count; i++) {
            String name = order.get(i);
            var columns = sources.get(name);
            for (PolyMesh source : columns) sizes[i] = Math.addExact(sizes[i], source.getVertexCount());
            vertices += sizes[i];
            lights[i] = model.isIlluminatedBone(name) ? PolyRenderPolicy.illuminatedLight(light) : light;
            layout.add(new Part(columns.stream().map(PolyMesh::uploadKey).toList(), lights[i]));
        }
        long bytes = Math.multiplyExact(vertices, DefaultVertexFormat.ENTITY.getVertexSize());
        var lease = LOCAL.acquire(List.copyOf(layout), bytes, () -> new RigidPartMesh(sizes, (slot, builder) -> {
            for (PolyMesh source : sources.get(order.get(slot))) source.writeRaw(builder, lights[slot]);
        }));
        if (lease == null) return null;
        try {
            var mesh = lease.gpu();
            var batch = new FlywheelParts(lease, order.toArray(String[]::new), lights);
            for (int i = 0; i < count; i++) {
                output.put(order.get(i), new BakedBone(mesh.vertexBuffer(), VertexFormat.Mode.QUADS.indexCount(sizes[i]),
                        DefaultVertexFormat.ENTITY, batch, mesh.firstVertex(i)));
            }
            if (!world && lease.uploaded() && PolyMeshGpuRenderer.observer != null)
                PolyMeshGpuRenderer.observer.uploaded(true, mesh.vertexCount());
            LOG.debug("{} {} {} parts, {} vertices", lease.uploaded() ? "Uploaded" : "Reused", count, world ? "world" : "hand", mesh.vertexCount());
            return batch;
        } catch (RuntimeException | Error error) {
            lease.close();
            throw error;
        }
    }

    @Override
    public boolean draw(List<DrawEntry> entries, int frame, GpuTextureView color, GpuTextureView depth,
                        GpuTextureView texture, GpuTextureView lightmap, GpuSampler linear, GpuSampler nearest,
                        boolean apertureClip) {
        if (unavailable || entries.size() != matrices.length || depth == null) return false;
        if (apertureClip && Aperture.PIPELINE == null) return false;
        var world = entries.getFirst().world();
        var target = net.minecraft.client.Minecraft.getInstance().getMainRenderTarget();
        if (world == null) {
            var hand = dev.engine_room.flywheel.api.skin.HandTarget.capture(target);
            if (hand == null || !hand.matches(color, depth)) return false;
        } else if (RenderSystem.outputColorTextureOverride != null || RenderSystem.outputDepthTextureOverride != null
                || target.getColorTextureView() != color || target.getDepthTextureView() != depth) {
            return false;
        }
        var display = entries.getFirst().display();
        var textureId = entries.getFirst().texture();
        for (int i = 0; i < matrices.length; i++) {
            DrawEntry entry = entries.get(i);
            if (entry.world() != world || !java.util.Objects.equals(entry.display(), display)
                    || entry.bone().batch != this || entry.bone().firstVertex != mesh.firstVertex(i)
                    || !textureId.equals(entry.texture())) return false;
        }

        var selected = mesh;
        var appearance = com.tacz.guns.client.renderer.item.ItemSkins.model(display);
        if (appearance != null) {
            try {
                var replacement = world == null ? appearance.prepare(binding, names, lights)
                        : appearance.prepareWorld(binding, names, lights, display);
                if (replacement != null) {
                    texture = net.minecraft.client.Minecraft.getInstance().getTextureManager()
                            .getTexture(appearance.texture).getTextureView();
                    selected = replacement;
                }
            } catch (RuntimeException failure) {
                LOG.warn("Keeping original display geometry for this group", failure);
                return false;
            }
        }
        for (int i = 0; i < matrices.length; i++) matrices[i] = entries.get(i).model();
        boolean drawn;
        try {
            drawn = submit(selected, matrices, frame, color, depth, texture, lightmap, linear, nearest,
                    world == null ? "Flywheel rigid hand" : "Flywheel rigid world", apertureClip, false);
        } finally {
            Arrays.fill(matrices, null);
        }
        if (!drawn) {
            unavailable = true;
            return false;
        }
        var observer = PolyMeshGpuRenderer.observer;
        if (observer != null) {
            if (world == null) observer.drawn(true, selected.vertexCount());
            else observer.worldDrawn(world.context(), display, selected != mesh, selected.vertexCount());
        }
        return true;
    }

    static PolyMeshGpuRenderer.Preview preview(PolyMeshModel model) {
        int count = 0;
        for (var name : model.getMeshMap().keySet()) if (!model.isTranslucentBone(name)) count++;
        if (count < 1 || count > RigidPartMesh.MAX_PARTS) return null;
        return new Preview(model, count);
    }

    // Independent of both light-level LRUs. No upload of the host's mesh and no protected
    // resources in the layout. The session owns all leases against this opaque binding.
    private static final class Preview implements PolyMeshGpuRenderer.Preview, BiPredicate<String, PoseStack> {
        private final Object binding = new Object();
        private final PolyMeshModel host;
        private final String[] names;
        private final int[] lights;
        private final Matrix4f[] poses;
        private int visited;
        private boolean complete, unavailable, drawn;

        Preview(PolyMeshModel host, int count) {
            this.host = host;
            names = new String[count];
            poses = new Matrix4f[count];
            Arrays.setAll(poses, i -> new Matrix4f());
            lights = new int[count];
            Arrays.fill(lights, PolyMeshGpuRenderer.FULL_BRIGHT);
        }

        @Override
        public boolean test(String name, PoseStack pose) {
            if (host.isTranslucentBone(name) || !host.getMeshMap().containsKey(name)) return true;
            int i = visited++;
            if (i >= names.length || (complete && !name.equals(names[i]))) {
                visited = names.length + 1;
                return false;
            }
            if (!complete) {
                for (int j = 0; j < i; j++) {
                    if (name.equals(names[j])) {
                        visited = names.length + 1;
                        return false;
                    }
                }
                names[i] = name;
            }
            poses[i].set(pose.last().pose());
            return true;
        }

        @Override
        public boolean draw(PolyMeshModel model, PoseStack stack, Identifier key) {
            if (unavailable || model != host) return false;
            if (!FlwLibLink.INSTANCE.isShaderPackInUse()) return drawPreview(stack, key);
            // Iris extends BufferBuilder independently of getVertexFormat() in a level pass.
            // Keep precompile, upload and draw together in Flywheel's synchronous GUI scope.
            return FlwLibLink.INSTANCE.drawOutsideIris(() -> drawn = drawPreview(stack, key)) && drawn;
        }

        private boolean drawPreview(PoseStack stack, Identifier key) {
            var color = RenderSystem.outputColorTextureOverride;
            var depth = RenderSystem.outputDepthTextureOverride;
            var mc = Minecraft.getInstance();
            var main = mc.getMainRenderTarget();
            if (color == null || depth == null || color == main.getColorTextureView()
                    || depth == main.getDepthTextureView() || color.getWidth(0) != depth.getWidth(0)
                    || color.getHeight(0) != depth.getHeight(0)) return false;
            var appearance = ItemSkins.model(key);
            if (appearance == null || appearance.asset.partCount() != names.length) return false;
            visited = 0;
            host.visitBones(stack, true, this);
            if (visited != names.length) return false;
            RigidPartMesh replacement;
            GpuTextureView texture, lightmap;
            try {
                if (RigidPartMesh.pipeline().getVertexFormat() != DefaultVertexFormat.ENTITY) return false;
                if (!complete && !RigidPartMesh.supported()) return false;
                complete = true;
                lightmap = mc.gameRenderer.lightmap();
                if (lightmap == null) return false;
                texture = mc.getTextureManager().getTexture(appearance.texture).getTextureView();
                replacement = appearance.preparePreview(binding, names, lights);
                if (replacement == null) return false;
            } catch (RuntimeException | LinkageError error) {
                unavailable = true;
                LOG.warn("Cannot prepare workbench mesh, keeping host geometry", error);
                return false;
            }
            var samplers = RenderSystem.getSamplerCache();
            unavailable = !submit(replacement, poses, PolyMeshGpuRenderer.currentFrame(), color, depth,
                    texture, lightmap, samplers.getClampToEdge(FilterMode.LINEAR),
                    samplers.getClampToEdge(FilterMode.NEAREST), "Flywheel workbench", false, true);
            if (!unavailable && PolyMeshGpuRenderer.observer != null)
                PolyMeshGpuRenderer.observer.previewDrawn(key, replacement.vertexCount());
            return !unavailable;
        }

        @Override public void close() { ItemSkins.releaseBatch(binding); }
    }

    // Only used for vanilla first person. Iris injects the same comparison into its hand program.
    private static final class Aperture {
        static final RenderPipeline PIPELINE = create();

        private static RenderPipeline create() {
            try {
                return RigidPartMesh.cutoutBuilder(Identifier.parse("tacz:pipeline/flywheel_scope_clip"),
                                Identifier.parse("tacz:core/mesh_entity_scope_clip"))
                        .withSampler(ScopeDepthCopyState.MASK_WORLD_SAMPLER_UNIFORM)
                        .withSampler(ScopeDepthCopyState.APERTURE_SAMPLER_UNIFORM)
                        .build();
            } catch (NoSuchMethodError olderFlywheel) {
                LOG.warn("Flywheel has no cutout material variant. Using TaCZ's original scope pipeline.");
                return null;
            }
        }
    }

    private static boolean submit(RigidPartMesh selected, Matrix4fc[] matrices, int frame,
                                  GpuTextureView color, GpuTextureView depth, GpuTextureView texture,
                                  GpuTextureView lightmap, GpuSampler linear, GpuSampler nearest, String label,
                                  boolean apertureClip, boolean preview) {
        var indices = RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
        GpuBufferSlice palette;
        GpuBufferSlice transforms;
        com.mojang.blaze3d.buffers.GpuBuffer indexBuffer;
        try {
            palette = selected.prepare(frame, matrices);
            transforms = RenderSystem.getDynamicUniforms().writeTransform(
                    new Matrix4f(RenderSystem.getModelViewMatrix()), WHITE, ZERO, IDENTITY);
            indexBuffer = indices.getBuffer(VertexFormat.Mode.QUADS.indexCount(selected.vertexCount()));
        } catch (RuntimeException | LinkageError failure) {
            LOG.warn("Flywheel part preparation failed for {}", label, failure);
            return false;
        }

        // Resolve live depth views before opening the render pass. A missing pair keeps the
        // granted model and uses ordinary cutout rendering for this draw.
        var worldView = apertureClip ? ScopePipRenderState.worldDepthViewFor(ScopeDepthCopyState.worldDepthTarget()) : null;
        var lensView = apertureClip ? ScopePipRenderState.apertureDepthViewFor(ScopeDepthCopyState.apertureDepthTarget()) : null;
        boolean clip = worldView != null && lensView != null;
        // Once submitted, propagate errors to TML's existing session guard. Never replay a partial pass.
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        try (var pass = encoder.createRenderPass(() -> label,
                color, OptionalInt.empty(),
                depth, OptionalDouble.empty())) {
            pass.setPipeline(preview ? RigidPartMesh.previewPipeline() : clip ? Aperture.PIPELINE : RigidPartMesh.pipeline());
            if (clip) {
                pass.bindTexture(ScopeDepthCopyState.MASK_WORLD_SAMPLER_UNIFORM, worldView, nearest);
                pass.bindTexture(ScopeDepthCopyState.APERTURE_SAMPLER_UNIFORM, lensView, nearest);
            }
            var scissor = RenderSystem.getScissorStateForRenderTypeDraws();
            if (scissor.enabled()) pass.enableScissor(scissor.x(), scissor.y(), scissor.width(), scissor.height());
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("DynamicTransforms", transforms);
            pass.bindTexture("Sampler0", texture, linear);
            pass.bindTexture("Sampler2", lightmap, nearest);
            selected.draw(pass, palette, indexBuffer, indices.type());
        }
        return true;
    }

    @Override
    public void close() {
        com.tacz.guns.client.renderer.item.ItemSkins.releaseBatch(binding);
        lease.close();
    }
}
