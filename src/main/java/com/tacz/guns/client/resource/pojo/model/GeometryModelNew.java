package com.tacz.guns.client.resource.pojo.model;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

import com.google.gson.annotations.SerializedName;

import javax.annotation.Nullable;
import java.util.List;

public class GeometryModelNew {
    @SerializedName("description")
    private Description description;

    @SerializedName("bones")
    @Nullable
    private List<BonesItem> bones;

    public Description getDescription() {
        return description;
    }

    @Nullable
    public List<BonesItem> getBones() {
        return bones;
    }

    public GeometryModelNew deco() {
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
        ModelBinary.optional(out, description, Description::writeProduct);
        ModelBinary.list(out, bones, BonesItem::writeProduct);
    }

    static GeometryModelNew readProduct(DataInputStream in) throws IOException {
        var result = new GeometryModelNew();
        result.description = ModelBinary.optional(in, Description::readProduct);
        result.bones = ModelBinary.list(in, BonesItem::readProduct);
        return result;
    }
}
