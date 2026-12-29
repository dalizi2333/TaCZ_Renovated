package com.tacz.guns.compat.meshloader.core;

import com.tacz.guns.compat.meshloader.config.MeshyConfig;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.neoforged.neoforge.common.ModConfigSpec;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/**
 * 一根骨骼上的一份 poly_mesh：解析为骨骼本地坐标数组（SoA 布局）。
 *
 * <p>顶点写入与移植版 {@code BedrockCubeBox#compile} 对齐：位置/法线手动乘矩阵后
 * 以裸坐标写入，{@code setNormal} <b>不再</b>传 Pose（26.2 的
 * {@code setNormal(Pose,FFF)} 会再乘一次法线矩阵）。</p>
 *
 * <p>三角形按上游 TML 语义展开为「第 4 顶点重复第 3 顶点」的退化 quad
 * （QUADS 拓扑下的标准三角形表达）。纯三角网格因此多付 ~33% 顶点；
 * 导入期三角形配对是后续性能方向（docs/TML_PERF_DIRECTIONS_2026_08_29.md 方向 2），
 * 本轮保持与上游一致的展开方式，先保正确性。</p>
 *
 * <p>移植自 VellEagle/TacZMeshLoader 1.21.1_fabric (GPL-3.0)。</p>
 */
@OnlyIn(Dist.CLIENT)
public class PolyMesh extends PolyMeshData {

    // Immutable per decoded mesh. A GPU layout can outlive its CPU columns without retaining them.
    private final Object uploadKey = new Object();

    public Object uploadKey() {
        return uploadKey;
    }

    private PolyMesh(float[][] columns) {
        super(columns);
    }

    public static String parserVersion() {
        return "tacz-geo-1-" + flag(MeshyConfig.POLY_PREFER_PACK_NORMALS, false)
                + "-" + flag(MeshyConfig.POLY_MIRROR_REVERSE_WINDING, true)
                + "-" + flag(MeshyConfig.POLY_INVERT_NORMALS, false);
    }

    public void writeProduct(DataOutputStream out) throws IOException {
        out.writeInt(vertexCount);
        for (float[] column : new float[][]{bakedX, bakedY, bakedZ, bakedNX, bakedNY, bakedNZ, bakedU, bakedV})
            for (float value : column) out.writeFloat(value);
    }

    public static PolyMesh readProduct(DataInputStream in) throws IOException {
        int size = in.readInt();
        if (size <= 0 || size > in.available() / 32) throw new IOException("Invalid mesh product size");
        float[][] columns = new float[8][size];
        for (float[] column : columns)
            for (int i = 0; i < size; i++) column[i] = in.readFloat();
        return new PolyMesh(columns);
    }

    public PolyMesh(JsonObject meshObj, float texWidth, float texHeight, float[] absPivot) {
        super(meshObj, texWidth, texHeight, absPivot,
                flag(MeshyConfig.POLY_PREFER_PACK_NORMALS, false),
                flag(MeshyConfig.POLY_MIRROR_REVERSE_WINDING, true),
                flag(MeshyConfig.POLY_INVERT_NORMALS, false));
    }

    /**
     * Collector 路径：热循环把矩阵系数提到局部变量，零分配。
     * 法线写入与 {@code BedrockCubeBox} 一样用裸值，避免二次变换。
     */
    public void compile(PoseStack.Pose pose, VertexConsumer consumer,
                        int light, int overlay, float red, float green, float blue, float alpha) {
        if (vertexCount == 0) {
            return;
        }
        Matrix4f m = pose.pose();
        Matrix3f n = pose.normal();
        final float a00 = m.m00(), a01 = m.m01(), a02 = m.m02();
        final float a10 = m.m10(), a11 = m.m11(), a12 = m.m12();
        final float a20 = m.m20(), a21 = m.m21(), a22 = m.m22();
        final float a30 = m.m30(), a31 = m.m31(), a32 = m.m32();
        final float n00 = n.m00(), n01 = n.m01(), n02 = n.m02();
        final float n10 = n.m10(), n11 = n.m11(), n12 = n.m12();
        final float n20 = n.m20(), n21 = n.m21(), n22 = n.m22();
        for (int i = 0; i < vertexCount; i++) {
            float x = bakedX[i], y = bakedY[i], z = bakedZ[i];
            float px = a00 * x + a10 * y + a20 * z + a30;
            float py = a01 * x + a11 * y + a21 * z + a31;
            float pz = a02 * x + a12 * y + a22 * z + a32;
            float nx = bakedNX[i], ny = bakedNY[i], nz = bakedNZ[i];
            float tnx = n00 * nx + n10 * ny + n20 * nz;
            float tny = n01 * nx + n11 * ny + n21 * nz;
            float tnz = n02 * nx + n12 * ny + n22 * nz;
            consumer.addVertex(px, py, pz)
                    .setColor(red, green, blue, alpha)
                    .setUv(bakedU[i], bakedV[i])
                    .setOverlay(overlay)
                    .setLight(light)
                    .setNormal(tnx, tny, tnz);
        }
    }

    /**
     * GPU 烘焙：顶点保持<b>骨骼本地</b>坐标写入，变换交给绘制时的
     * DynamicTransforms.ModelViewMat（{@code PolyMeshGpuRenderer} 每骨骼写一次）。
     * light 直接烘进 UV2 —— GPU 路径靠 {@code quantizeLight} + 重烘节流吸收光照变化。
     */
    public void writeRaw(BufferBuilder builder, int light) {
        if (vertexCount == 0) {
            return;
        }
        for (int i = 0; i < vertexCount; i++) {
            builder.addVertex(bakedX[i], bakedY[i], bakedZ[i])
                    .setColor(1f, 1f, 1f, 1f)
                    .setUv(bakedU[i], bakedV[i])
                    .setOverlay(OverlayTexture.NO_OVERLAY)
                    .setLight(light)
                    .setNormal(bakedNX[i], bakedNY[i], bakedNZ[i]);
        }
    }

    /** 配置项可能还没被赋值—— 取不到就按声明的默认值。 */
    private static boolean flag(ModConfigSpec.BooleanValue value, boolean fallback) {
        return value == null ? fallback : value.get();
    }

}
