package com.tacz.guns.compat.meshloader.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.nio.ByteBuffer;

/**
 * Host-independent poly_mesh for one part. Coordinates are relative to the supplied pivot, in blocks.
 * Derived from the existing VellEagle/TacZMeshLoader 1.21.1_fabric port (GPL-3.0).
 */
public class PolyMeshData {
    private static final boolean FLIP_MODEL_X       = false;
    private static final boolean FLIP_MODEL_Y       = true;
    private static final boolean FLIP_UV_V          = true;

    /**
     * 位置翻转对法线的效果 = 逐分量乘上翻转符号（{@code D * n}，D=diag(sx,sy,sz)）。
     * 这是「镜像后该面的朝外法线」，与 {@code BedrockPolygon} 对 mirror 的处理同构
     * （那边是 {@code normal.mul(-1,1,1)} + 反转顶点顺序）。
     */
    private static final float NORMAL_SX = FLIP_MODEL_X ? -1f : 1f;
    private static final float NORMAL_SY = FLIP_MODEL_Y ? -1f : 1f;
    private static final float NORMAL_SZ = 1f;
    /** 翻转了奇数个轴 = 镜像 ⇒ 绕序与法线的一致性需要开关介入（见下面三个配置项）。 */
    private static final boolean MIRROR = (NORMAL_SX * NORMAL_SY * NORMAL_SZ) < 0f;

    protected final float[] bakedX, bakedY, bakedZ;
    protected final float[] bakedNX, bakedNY, bakedNZ;
    protected final float[] bakedU, bakedV;
    protected final int vertexCount;

    /** Adopt eight already baked columns from a host without retaining a second vertex representation. */
    protected PolyMeshData(float[][] columns) {
        if (columns.length != 8) throw new IllegalArgumentException("Expected XYZ, normal XYZ and UV");
        vertexCount = columns[0].length;
        for (float[] column : columns)
            if (column.length != vertexCount) throw new IllegalArgumentException("Mismatched poly mesh columns");
        bakedX = columns[0]; bakedY = columns[1]; bakedZ = columns[2];
        bakedNX = columns[3]; bakedNY = columns[4]; bakedNZ = columns[5];
        bakedU = columns[6]; bakedV = columns[7];
    }

    public PolyMeshData(JsonObject meshObj, float texWidth, float texHeight, float[] absPivot,
                        boolean preferNormals, boolean mirrorWinding, boolean invertNormals) {
        float pivotX = absPivot[0], pivotY = absPivot[1], pivotZ = absPivot[2];

        boolean normalizedUvs = meshObj.has("normalized_uvs") && meshObj.get("normalized_uvs").getAsBoolean();
        float[][] positions = parse2DArray(meshObj.getAsJsonArray("positions"), 3);
        float[][] normals   = parse2DArray(meshObj.getAsJsonArray("normals"), 3);
        float[][] uvs       = parse2DArray(meshObj.getAsJsonArray("uvs"), 2);
        int[][][] polys     = parse3DArray(meshObj.getAsJsonArray("polys"));

        int totalVerts = 0;
        for (int[][] poly : polys) {
            if (poly.length >= 3) {
                totalVerts += (poly.length == 3) ? 4 : poly.length;
            }
        }
        this.vertexCount = totalVerts;
        this.bakedX  = new float[totalVerts]; this.bakedY  = new float[totalVerts]; this.bakedZ  = new float[totalVerts];
        this.bakedNX = new float[totalVerts]; this.bakedNY = new float[totalVerts]; this.bakedNZ = new float[totalVerts];
        this.bakedU  = new float[totalVerts]; this.bakedV  = new float[totalVerts];

        // 枪包给了 normals 数组才有得选，没有就只能平面着色（parse2DArray 对缺失返回空数组）；
        // 并且要求每个面引用的法线索引都在范围内 —— 少一个元素就整体退回平面着色，而不是在
        // 烘焙中途抛 AIOOBE（这个构造函数在模型解析线程上跑，抛出 = 整个 mesh 丢失）。
        boolean preferPackNormals = preferNormals
                && normals != null && normals.length > 0;
        if (preferPackNormals) {
            for (int[][] poly : polys) {
                for (int[] vi : poly) {
                    if (vi[1] < 0 || vi[1] >= normals.length) {
                        preferPackNormals = false;
                        break;
                    }
                }
                if (!preferPackNormals) {
                    break;
                }
            }
        }
        // 整个模型用同一组开关，逐项读配置没有意义（这个循环是 O(面数)）。
        boolean reverseWinding = MIRROR && mirrorWinding;
        float nSign = invertNormals ? -1f : 1f;
        // 面里最多几个顶点：不逐面 new（这个循环在每个模型的每个 mesh 上跑）。
        int maxFaceVerts = 4;
        for (int[][] poly : polys) {
            if (poly.length > maxFaceVerts) {
                maxFaceVerts = poly.length;
            }
        }
        int[] faceOrder = new int[maxFaceVerts];

        int vIdx = 0;
        for (int[][] poly : polys) {
            if (poly.length < 3) {
                continue;
            }
            // 发射顺序。三角形要按 QUADS 拓扑展开成「第 4 顶点重复第 3 顶点」；
            // 需要反绕序时（镜像 + MeshPolyMirrorReverseWinding）整体倒过来即可 ——
            // 三角形展开后 [0,1,2,2] 反过来是 [2,2,1,0]，退化三角形在前，
            // 有效三角形 (2,1,0) 的朝向正好相反 ✓。
            int drawCount = (poly.length == 3) ? 4 : poly.length;
            int[] order = faceOrder;
            if (poly.length == 3) {
                order[0] = 0; order[1] = 1; order[2] = 2; order[3] = 2;
            } else {
                for (int i = 0; i < drawCount; i++) {
                    order[i] = i;
                }
            }
            if (reverseWinding) {
                for (int a = 0, b = drawCount - 1; a < b; a++, b--) {
                    int t = order[a]; order[a] = order[b]; order[b] = t;
                }
            }

            // 平面法线：始终从**原始（未翻转）顺序**的前三个顶点求叉积，再乘翻转符号
            // （见 NORMAL_SX 的注释）。发射顺序反过来只影响「哪一面算正面」，不影响朝外方向，
            // 所以这里刻意**不**跟着 faceOrder 走 —— 跟着走等于把 D 乘两遍，法线会翻回错误的一侧。
            float faceNx = 0, faceNy = 0, faceNz = 0;
            boolean usePackNormals = preferPackNormals;
            if (!usePackNormals) {
                float[] v0 = positions[poly[0][0]];
                float[] v1 = positions[poly[1][0]];
                float[] v2 = positions[poly[2][0]];
                float ux = v1[0] - v0[0], uy = v1[1] - v0[1], uz = v1[2] - v0[2];
                float vx = v2[0] - v0[0], vy = v2[1] - v0[1], vz = v2[2] - v0[2];
                faceNx = uy * vz - uz * vy;
                faceNy = uz * vx - ux * vz;
                faceNz = ux * vy - uy * vx;
                float len = (float) Math.sqrt(faceNx * faceNx + faceNy * faceNy + faceNz * faceNz);
                if (len > 1e-6f) {
                    faceNx /= len;
                    faceNy /= len;
                    faceNz /= len;
                } else {
                    // 退化面（三点共线）：叉积给不出方向。留零向量在光影里 normalize() 会出 NaN
                    // （表现是这一面带随机高光），所以退回枪包的逐顶点法线，实在没有就写一个
                    // 确定方向 —— 面积为 0 的面画不出像素，方向不影响外观。
                    usePackNormals = normals != null && normals.length > 0;
                    if (!usePackNormals) {
                        faceNx = 0f; faceNy = NORMAL_SY; faceNz = 0f;
                    }
                }
            }
            for (int i = 0; i < drawCount; i++) {
                int[] vi = poly[order[i]];
                float[] pos = positions[vi[0]];
                float[] uv = uvs[vi[2]];
                bakedX[vIdx] = (FLIP_MODEL_X ? -(pos[0] - pivotX) : (pos[0] - pivotX)) / 16.0f;
                bakedY[vIdx] = (FLIP_MODEL_Y ? -(pos[1] - pivotY) : (pos[1] - pivotY)) / 16.0f;
                bakedZ[vIdx] = (pos[2] - pivotZ) / 16.0f;
                if (usePackNormals) {
                    float[] n = normals[vi[1]];
                    bakedNX[vIdx] = nSign * NORMAL_SX * n[0];
                    bakedNY[vIdx] = nSign * NORMAL_SY * n[1];
                    bakedNZ[vIdx] = nSign * NORMAL_SZ * n[2];
                } else {
                    bakedNX[vIdx] = nSign * NORMAL_SX * faceNx;
                    bakedNY[vIdx] = nSign * NORMAL_SY * faceNy;
                    bakedNZ[vIdx] = nSign * NORMAL_SZ * faceNz;
                }
                bakedU[vIdx] = normalizedUvs ? uv[0] : (uv[0] / texWidth);
                float v = normalizedUvs ? uv[1] : (uv[1] / texHeight);
                bakedV[vIdx] = FLIP_UV_V ? 1.0f - v : v;
                vIdx++;
            }
        }
    }

    public int getVertexCount() {
        return vertexCount;
    }


    /** Emit two triangles per quad, including the original loader's padding for triangular faces. */
    public void writeTriangles(ByteBuffer output, int bone) {
        if ((vertexCount & 3) != 0 || bone < 0 || bone > 65535)
            throw new IllegalArgumentException("Expected complete quads and a valid part slot");
        for (int i = 0; i < vertexCount; i += 4) {
            vertex(output, i, bone);
            vertex(output, i + 1, bone);
            vertex(output, i + 2, bone);
            vertex(output, i + 2, bone);
            vertex(output, i + 3, bone);
            vertex(output, i, bone);
        }
    }

    private void vertex(ByteBuffer out, int i, int bone) {
        out.putFloat(bakedX[i]).putFloat(bakedY[i]).putFloat(bakedZ[i]);
        out.putFloat(bakedU[i]).putFloat(bakedV[i]);
        out.putFloat(bakedNX[i]).putFloat(bakedNY[i]).putFloat(bakedNZ[i]).putInt(bone);
    }

    private float[][] parse2DArray(JsonArray array, int dim) {
        if (array == null) {
            return new float[0][0];
        }
        float[][] result = new float[array.size()][dim];
        for (int i = 0; i < array.size(); i++) {
            JsonArray sub = array.get(i).getAsJsonArray();
            for (int j = 0; j < Math.min(dim, sub.size()); j++) {
                result[i][j] = sub.get(j).getAsFloat();
            }
        }
        return result;
    }

    private int[][][] parse3DArray(JsonArray array) {
        if (array == null) {
            return new int[0][0][0];
        }
        int[][][] result = new int[array.size()][][];
        for (int i = 0; i < array.size(); i++) {
            JsonArray face = array.get(i).getAsJsonArray();
            result[i] = new int[face.size()][3];
            for (int j = 0; j < face.size(); j++) {
                JsonArray vd = face.get(j).getAsJsonArray();
                result[i][j][0] = vd.get(0).getAsInt();
                result[i][j][1] = vd.get(1).getAsInt();
                result[i][j][2] = vd.get(2).getAsInt();
            }
        }
        return result;
    }
}
