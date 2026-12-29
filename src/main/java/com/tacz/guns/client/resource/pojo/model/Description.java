package com.tacz.guns.client.resource.pojo.model;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

import com.google.gson.annotations.SerializedName;

import java.util.List;

public class Description {
    @SerializedName("texture_height")
    private int textureHeight;

    @SerializedName("texture_width")
    private int textureWidth;

    @SerializedName("visible_bounds_height")
    private float visibleBoundsHeight;

    @SerializedName("visible_bounds_width")
    private float visibleBoundsWidth;

    @SerializedName("visible_bounds_offset")
    private List<Float> visibleBoundsOffset;

    public int getTextureHeight() {
        return textureHeight;
    }

    public int getTextureWidth() {
        return textureWidth;
    }

    public float getVisibleBoundsHeight() {
        return visibleBoundsHeight;
    }

    public float getVisibleBoundsWidth() {
        return visibleBoundsWidth;
    }

    public List<Float> getVisibleBoundsOffset() {
        return visibleBoundsOffset;
    }

    void writeProduct(DataOutputStream out) throws IOException {
        out.writeInt(textureHeight);
        out.writeInt(textureWidth);
        out.writeFloat(visibleBoundsHeight);
        out.writeFloat(visibleBoundsWidth);
        ModelBinary.vector(out, visibleBoundsOffset);
    }

    static Description readProduct(DataInputStream in) throws IOException {
        var result = new Description();
        result.textureHeight = in.readInt();
        result.textureWidth = in.readInt();
        result.visibleBoundsHeight = in.readFloat();
        result.visibleBoundsWidth = in.readFloat();
        result.visibleBoundsOffset = ModelBinary.vector(in);
        return result;
    }
}
