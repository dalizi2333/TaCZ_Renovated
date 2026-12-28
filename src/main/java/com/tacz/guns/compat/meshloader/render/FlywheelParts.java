package com.tacz.guns.compat.meshloader.render;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.tacz.guns.compat.meshloader.config.PolyRenderPolicy;
import com.tacz.guns.compat.meshloader.core.PolyMesh;
import com.tacz.guns.compat.meshloader.core.PolyMeshModel;
import com.tacz.guns.compat.meshloader.render.PolyMeshGpuRenderer.BakedBone;
import com.tacz.guns.compat.meshloader.render.PolyMeshGpuRenderer.DrawEntry;
import dev.engine_room.flywheel.backend.item.RigidPartMesh;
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

/** Optional companion backend. Only loaded on a matching client with Flywheel. */
final class FlywheelParts implements PolyMeshGpuRenderer.HandBatch {
    private static final Logger LOG = LoggerFactory.getLogger("TaCZ Flywheel");
    private static final Vector4f WHITE = new Vector4f(1);
    private static final Vector3f ZERO = new Vector3f();
    private static final Matrix4f IDENTITY = new Matrix4f();
    private final RigidPartMesh mesh;
    private final Matrix4fc[] matrices;
    private boolean unavailable;
    private final Object binding = new Object();
    private final String[] names;
    private final int[] lights;

    private FlywheelParts(RigidPartMesh mesh, String[] names, int[] lights) {
        this.names = names;
        this.lights = lights;
        this.mesh = mesh;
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
        for (int i = 0; i < count; i++) {
            for (PolyMesh source : sources.get(order.get(i))) {
                sizes[i] = Math.addExact(sizes[i], source.getVertexCount());
            }
        }
        int[] lights = new int[count];
        var mesh = new RigidPartMesh(sizes, (slot, builder) -> {
            String name = order.get(slot);
            int key = model.isIlluminatedBone(name) ? PolyRenderPolicy.illuminatedLight(light) : light;
            lights[slot] = key;
            for (PolyMesh source : sources.get(name)) source.writeRaw(builder, key);
        });
        try {
            var batch = new FlywheelParts(mesh, order.toArray(String[]::new), lights);
            for (int i = 0; i < count; i++) {
                output.put(order.get(i), new BakedBone(mesh.vertexBuffer(), VertexFormat.Mode.QUADS.indexCount(sizes[i]),
                        DefaultVertexFormat.ENTITY, batch, mesh.firstVertex(i)));
            }
            if (!world && PolyMeshGpuRenderer.observer != null)
                PolyMeshGpuRenderer.observer.uploaded(true, mesh.vertexCount());
            LOG.debug("Uploaded {} {} parts, {} vertices", count, world ? "world" : "hand", mesh.vertexCount());
            return batch;
        } catch (RuntimeException | Error error) {
            mesh.close();
            throw error;
        }
    }

    @Override
    public boolean draw(List<DrawEntry> entries, int frame, GpuTextureView color, GpuTextureView depth,
                        GpuTextureView texture, GpuTextureView lightmap, GpuSampler linear, GpuSampler nearest) {
        if (unavailable || entries.size() != matrices.length || depth == null) return false;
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
        var indices = RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
        GpuBufferSlice palette;
        GpuBufferSlice transforms;
        com.mojang.blaze3d.buffers.GpuBuffer indexBuffer;
        try {
            for (int i = 0; i < matrices.length; i++) matrices[i] = entries.get(i).model();
            palette = selected.prepare(frame, matrices);
            transforms = RenderSystem.getDynamicUniforms().writeTransform(
                    new Matrix4f(RenderSystem.getModelViewMatrix()), WHITE, ZERO, IDENTITY);
            indexBuffer = indices.getBuffer(VertexFormat.Mode.QUADS.indexCount(selected.vertexCount()));
        } catch (RuntimeException | LinkageError failure) {
            unavailable = true;
            LOG.warn("Flywheel part preparation failed, using TML ranges for this mesh", failure);
            return false;
        } finally {
            Arrays.fill(matrices, null);
        }

        // Once submitted, propagate errors to TML's existing session guard. Never replay a partial pass.
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        try (var pass = encoder.createRenderPass(() -> world == null ? "Flywheel rigid hand" : "Flywheel rigid world",
                color, OptionalInt.empty(),
                depth, OptionalDouble.empty())) {
            pass.setPipeline(RigidPartMesh.pipeline());
            var scissor = RenderSystem.getScissorStateForRenderTypeDraws();
            if (scissor.enabled()) pass.enableScissor(scissor.x(), scissor.y(), scissor.width(), scissor.height());
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("DynamicTransforms", transforms);
            pass.bindTexture("Sampler0", texture, linear);
            pass.bindTexture("Sampler2", lightmap, nearest);
            selected.draw(pass, palette, indexBuffer, indices.type());
        }
        var observer = PolyMeshGpuRenderer.observer;
        if (observer != null) {
            if (world == null) observer.drawn(true, selected.vertexCount());
            else observer.worldDrawn(world.context(), display, selected != mesh, selected.vertexCount());
        }
        return true;
    }

    @Override
    public void close() {
        com.tacz.guns.client.renderer.item.ItemSkins.releaseBatch(binding);
        mesh.close();
    }
}
