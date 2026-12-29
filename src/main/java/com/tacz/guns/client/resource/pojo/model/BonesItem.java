package com.tacz.guns.client.resource.pojo.model;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

import com.google.gson.annotations.SerializedName;

import javax.annotation.Nullable;
import java.util.List;


public class BonesItem {
    @SerializedName("cubes")
    private List<CubesItem> cubes;

    @SerializedName("name")
    private String name;

    @SerializedName("pivot")
    private List<Float> pivot;

    @SerializedName("rotation")
    private List<Float> rotation;

    @SerializedName("parent")
    private String parent;

    @SerializedName("mirror")
    private boolean mirror = false;

    @Nullable
    public List<CubesItem> getCubes() {
        return cubes;
    }

    public String getName() {
        return name;
    }

    public List<Float> getPivot() {
        return pivot;
    }

    public List<Float> getRotation() {
        return rotation;
    }

    public String getParent() {
        return parent;
    }

    public boolean isMirror() {
        return mirror;
    }

    @Override
    public String toString() {
        return
                "BonesItem{" +
                        "cubes = '" + cubes + '\'' +
                        ",name = '" + name + '\'' +
                        ",pivot = '" + pivot + '\'' +
                        ",rotation = '" + rotation + '\'' +
                        ",parent = '" + parent + '\'' +
                        "}";
    }

    void writeProduct(DataOutputStream out) throws IOException {
        ModelBinary.list(out, cubes, CubesItem::writeProduct);
        ModelBinary.string(out, name);
        ModelBinary.vector(out, pivot);
        ModelBinary.vector(out, rotation);
        ModelBinary.string(out, parent);
        out.writeBoolean(mirror);
    }

    static BonesItem readProduct(DataInputStream in) throws IOException {
        var result = new BonesItem();
        result.cubes = ModelBinary.list(in, CubesItem::readProduct);
        result.name = ModelBinary.string(in);
        result.pivot = ModelBinary.vector(in);
        result.rotation = ModelBinary.vector(in);
        result.parent = ModelBinary.string(in);
        result.mirror = in.readBoolean();
        return result;
    }
}
