package cn.sh1rocu.tacz.compat.meshloader.render;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.VertexFormat;
import cn.sh1rocu.tacz.compat.meshloader.render.PolyMeshGpuRenderer.BakedBone;
import dev.engine_room.flywheel.api.skin.SkinAsset;
import net.minecraft.client.renderer.texture.OverlayTexture;

/** One session VBO. The ranges borrow it and never enter the host's retirement queue. */
public final class ShaderMesh implements AutoCloseable {
    private final GpuBuffer buffer;
    private final BakedBone[] ranges;

    private ShaderMesh(GpuBuffer buffer, VertexFormat format, int[] sizes) {
        this.buffer = buffer;
        ranges = new BakedBone[sizes.length];
        int first = 0;
        for (int i = 0; i < sizes.length; i++) {
            ranges[i] = new BakedBone(buffer, VertexFormat.Mode.QUADS.indexCount(sizes[i]), format, null, first);
            first += sizes[i];
        }
    }

    public GpuBuffer buffer() { return buffer; }
    BakedBone range(int index) { return ranges[index]; }

    @Override
    public void close() { buffer.close(); }

    public static ShaderMesh bake(SkinAsset asset, String[] names, int[] lights, VertexFormat format) {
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
        int bytes = Math.multiplyExact(total, format.getVertexSize());
        try (var scratch = new ByteBufferBuilder(bytes + 1024)) {
            var builder = new BufferBuilder(scratch, VertexFormat.Mode.QUADS, format);
            var quad = new Quad(builder);
            for (int i = 0; i < names.length; i++) {
                quad.light = lights[i];
                asset.part(names[i]).write(quad);
            }
            try (var data = builder.build()) {
                if (data == null || data.drawState().format() != format || data.vertexBuffer().remaining() != bytes)
                    return null;
                return new ShaderMesh(RenderSystem.getDevice().createBuffer(
                        () -> "tacz_session_shader", GpuBuffer.USAGE_VERTEX, data.vertexBuffer()), format, sizes);
            }
        }
    }

    // Run once on upload. Iris derives the face basis from the four positions and UVs.
    private static final class Quad implements SkinAsset.VertexWriter {
        final BufferBuilder builder;
        final float[] q = new float[20];
        int cursor, light;

        Quad(BufferBuilder builder) { this.builder = builder; }

        @Override
        public void vertex(float x, float y, float z, float u, float v) {
            q[cursor++] = x;
            q[cursor++] = y;
            q[cursor++] = z;
            q[cursor++] = u;
            q[cursor++] = v;
            if (cursor < q.length) return;
            cursor = 0;
            boolean point = true;
            for (int i = 0; i < 15; i += 5) point &= q[i + 3] == u && q[i + 4] == v;
            // FWS1 uses reflected Y. Restore the outside winding for Iris' quad normal.
            for (int i = 0; i < 4; i++) {
                int j = ((4 - i) & 3) * 5;
                float s = q[j + 3], t = q[j + 4];
                if (point) {
                    // A single palette texel has no tangent. Give it a small UV square
                    // wholly inside that texel, sampled with NEAREST. Keep mapped faces intact.
                    s = (Math.min(15, (int) (u * 16)) + (i == 1 || i == 2 ? .625f : .375f)) / 16;
                    t = (Math.min(15, (int) (v * 16)) + (i >= 2 ? .625f : .375f)) / 16;
                }
                builder.addVertex(q[j], q[j + 1], q[j + 2]).setColor(255, 255, 255, 255)
                        .setUv(s, t).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0, 0, -1);
            }
        }
    }
}
