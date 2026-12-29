package com.tacz.guns.client.resource.pojo.model;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

import com.google.gson.annotations.SerializedName;

import javax.annotation.Nullable;
import java.util.List;

public class BedrockModelPOJO {
    @SerializedName("format_version")
    private String formatVersion;

    @SerializedName("geometry.model")
    @Nullable
    private GeometryModelLegacy geometryModelLegacy;

    @SerializedName("minecraft:geometry")
    @Nullable
    private List<GeometryModelNew> geometryModelNew;

    public String getFormatVersion() {
        return formatVersion;
    }

    @Nullable
    public GeometryModelLegacy getGeometryModelLegacy() {
        return geometryModelLegacy;
    }

    @Nullable
    public GeometryModelNew getGeometryModelNew() {
        if (geometryModelNew == null) {
            return null;
        }
        return geometryModelNew.get(0);
    }

    void writeProduct(DataOutputStream out) throws IOException {
        ModelBinary.string(out, formatVersion);
        ModelBinary.optional(out, geometryModelLegacy, GeometryModelLegacy::writeProduct);
        ModelBinary.list(out, geometryModelNew, GeometryModelNew::writeProduct);
    }

    static BedrockModelPOJO readProduct(DataInputStream in) throws IOException {
        var result = new BedrockModelPOJO();
        result.formatVersion = ModelBinary.string(in);
        result.geometryModelLegacy = ModelBinary.optional(in, GeometryModelLegacy::readProduct);
        result.geometryModelNew = ModelBinary.list(in, GeometryModelNew::readProduct);
        return result;
    }
}
