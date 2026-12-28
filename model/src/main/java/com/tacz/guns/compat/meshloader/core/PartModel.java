package com.tacz.guns.compat.meshloader.core;

import com.google.gson.JsonParser;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;

/** TML poly_mesh parts only, in declaration order. View nodes and game bindings belong to the caller. */
public record PartModel(int width, int height, List<Part> parts) {
    public record Part(String name, float x, float y, float z, PolyMeshData mesh) {}

    public PartModel {
        parts = List.copyOf(parts);
        if (width <= 0 || height <= 0 || parts.isEmpty()) throw new IllegalArgumentException("Invalid part model");
    }

    public static PartModel read(Reader input) {
        var geometry = JsonParser.parseReader(input).getAsJsonObject()
                .getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject();
        var description = geometry.getAsJsonObject("description");
        int width = description.get("texture_width").getAsInt();
        int height = description.get("texture_height").getAsInt();
        var parts = new ArrayList<Part>();
        for (var value : geometry.getAsJsonArray("bones")) {
            var node = value.getAsJsonObject();
            if (!node.has("poly_mesh")) continue;
            var pivot = new float[3];
            if (node.has("pivot")) {
                var coordinates = node.getAsJsonArray("pivot");
                for (int i = 0; i < 3; i++) pivot[i] = coordinates.get(i).getAsFloat();
            }
            var mesh = new PolyMeshData(node.getAsJsonObject("poly_mesh"), width, height, pivot, false, true, false);
            if (mesh.getVertexCount() != 0)
                parts.add(new Part(node.get("name").getAsString(), pivot[0] / 16, -pivot[1] / 16, pivot[2] / 16, mesh));
        }
        return new PartModel(width, height, parts);
    }
}
