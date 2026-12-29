package com.tacz.guns.client.resource.pojo.model;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

import com.google.gson.annotations.SerializedName;

public class FaceItem {
    public static final FaceItem EMPTY = empty();

    @SerializedName("uv")
    private float[] uv;

    @SerializedName("uv_size")
    private float[] uvSize;

    public static FaceItem single16X() {
        FaceItem face = new FaceItem();
        face.uv = new float[]{0, 0};
        face.uvSize = new float[]{16, 16};
        return face;
    }

    private static FaceItem empty() {
        FaceItem face = new FaceItem();
        face.uv = new float[]{0, 0};
        face.uvSize = new float[]{0, 0};
        return face;
    }

    public float[] getUv() {
        return uv;
    }

    public float[] getUvSize() {
        return uvSize;
    }

    void writeProduct(DataOutputStream out) throws IOException {
        ModelBinary.array(out, uv);
        ModelBinary.array(out, uvSize);
    }

    static FaceItem readProduct(DataInputStream in) throws IOException {
        var result = new FaceItem();
        result.uv = ModelBinary.array(in);
        result.uvSize = ModelBinary.array(in);
        return result;
    }
}
