package com.tacz.guns.client.resource.pojo.model;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

import com.google.gson.annotations.SerializedName;

import javax.annotation.Nullable;
import java.util.List;

public class GeometryModelLegacy {
    @SerializedName("bones")
    @Nullable
    private List<BonesItem> bones;

    @SerializedName("textureheight")
    private int textureHeight;

    @SerializedName("texturewidth")
    private int textureWidth;

    @SerializedName("visible_bounds_height")
    private float visibleBoundsHeight;

    @SerializedName("visible_bounds_width")
    private float visibleBoundsWidth;

    @SerializedName("visible_bounds_offset")
    private List<Float> visibleBoundsOffset;

    @Nullable
    public List<BonesItem> getBones() {
        return bones;
    }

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

    public GeometryModelLegacy deco() {
        if (bones != null) {
            this.bones.forEach(bonesItem -> {
                if (bonesItem.getCubes() != null) {
                    bonesItem.getCubes().forEach(cubesItem -> {
                        if (!cubesItem.isHasMirror()) {
                            cubesItem.setMirror(bonesItem.isMirror());
                        }
                    });
                }
            });
        }
        return this;
    }

    void writeProduct(DataOutputStream out) throws IOException {
        ModelBinary.list(out, bones, BonesItem::writeProduct);
        out.writeInt(textureHeight);
        out.writeInt(textureWidth);
        out.writeFloat(visibleBoundsHeight);
        out.writeFloat(visibleBoundsWidth);
        ModelBinary.vector(out, visibleBoundsOffset);
    }

    static GeometryModelLegacy readProduct(DataInputStream in) throws IOException {
        var result = new GeometryModelLegacy();
        result.bones = ModelBinary.list(in, BonesItem::readProduct);
        result.textureHeight = in.readInt();
        result.textureWidth = in.readInt();
        result.visibleBoundsHeight = in.readFloat();
        result.visibleBoundsWidth = in.readFloat();
        result.visibleBoundsOffset = ModelBinary.vector(in);
        return result;
    }
}
