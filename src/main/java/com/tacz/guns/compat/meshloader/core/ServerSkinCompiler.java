package com.tacz.guns.compat.meshloader.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.engine_room.flywheel.api.asset.ServerAssetPacks;
import dev.engine_room.flywheel.api.database.PackSource;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Common-side exporter. Only rigid poly_mesh display parts enter FWS. Host bones still drive the gun. */
public final class ServerSkinCompiler {
    private final Map<String, PackSource.Input> files;

    private ServerSkinCompiler(Map<String, PackSource.Input> files) {
        this.files = files;
    }

    public static void install() {
        ServerAssetPacks.register("tacz", "skin.json", "tacz-poly-1", false, files -> new ServerSkinCompiler(files).compile());
    }

    private PackSource.Input local(String file, String suffix) throws IOException {
        var input = files.get(file);
        if (input == null || !file.endsWith(suffix) || file.startsWith("/") || file.contains(":")
                || java.util.List.of(file.split("/")).contains(".."))
            throw new IOException("Expected a local display input");
        return input;
    }

    private JsonObject json(String file) throws IOException {
        try (var input = local(file, ".json").open()) {
            byte[] data = input.readNBytes((4 << 20) + 1);
            if (data.length > 4 << 20) throw new IOException("Oversized display JSON");
            return JsonParser.parseString(new String(data, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private void image(DataOutputStream out, String name, int size) throws IOException {
        try (var input = local(name, ".png").open(); var stream = new MemoryCacheImageInputStream(input)) {
            var reader = ImageIO.getImageReadersByFormatName("PNG").next();
            try {
                reader.setInput(stream, true, true);
                if (reader.getWidth(0) != size || reader.getHeight(0) != size)
                    throw new IOException("Incompatible display texture dimensions");
                var image = reader.read(0);
                for (int y = 0; y < size; y++)
                    for (int x = 0; x < size; x++) out.writeInt(image.getRGB(x, y));
            } finally {
                reader.dispose();
            }
        }
    }

    private static void vertex(DataOutputStream out, float value, boolean uv) throws IOException {
        float limit = uv ? 1 : 2;
        if (!Float.isFinite(value) || value < (uv ? 0 : -limit) || value > limit)
            throw new IOException("Display vertex outside FWS bounds");
        out.writeShort(Math.round(value * (uv ? 65535 : 1024)));
    }

    byte[] compile() throws IOException {
        var manifest = json("skin.json");
        boolean pbr = manifest.has("normal");
        if (!Set.of("version", "model", "palette", "icon", "normal", "specular").containsAll(manifest.keySet())
                || manifest.get("version").getAsBigDecimal().intValueExact() != 1 || pbr != manifest.has("specular"))
            throw new IOException("Unsupported display manifest");
        var models = json(manifest.get("model").getAsString()).getAsJsonArray("minecraft:geometry");
        if (models.size() != 1) throw new IOException("Expected one Bedrock geometry");
        var model = models.get(0).getAsJsonObject();
        var description = model.getAsJsonObject("description");
        float width = description.get("texture_width").getAsFloat();
        float height = description.get("texture_height").getAsFloat();
        if (!(width > 0 && height > 0) || !Float.isFinite(width) || !Float.isFinite(height))
            throw new IOException("Invalid UV scale");
        var bones = model.getAsJsonArray("bones");
        int parts = 0;
        for (var entry : bones) {
            var bone = entry.getAsJsonObject();
            if (bone.has("cubes") && !bone.getAsJsonArray("cubes").isEmpty())
                throw new IOException("FWS display parts require poly_mesh");
            if (bone.has("poly_mesh")) parts++;
        }
        if (parts < 1 || parts > 32) throw new IOException("Expected 1..32 rigid display parts");

        var bytes = new ByteArrayOutputStream();
        var names = new HashSet<String>();
        try (var out = new DataOutputStream(bytes)) {
            out.writeInt(pbr ? 0x46575332 : 0x46575331);
            image(out, manifest.get("palette").getAsString(), 16);
            image(out, manifest.get("icon").getAsString(), 32);
            out.writeByte(parts);
            int faces = 0;
            for (var entry : bones) {
                var bone = entry.getAsJsonObject();
                if (!bone.has("poly_mesh")) continue;
                var name = bone.get("name").getAsString();
                if (!name.matches("[A-Za-z0-9_.-]{1,64}") || !names.add(name))
                    throw new IOException("Invalid rigid part name");
                var origin = bone.getAsJsonArray("pivot");
                if (origin.size() != 3) throw new IOException("Expected a 3D pivot");
                var pivot = new float[]{origin.get(0).getAsFloat(), origin.get(1).getAsFloat(), origin.get(2).getAsFloat()};
                var mesh = bone.getAsJsonObject("poly_mesh");
                var polys = mesh.getAsJsonArray("polys");
                if (polys.isEmpty() || (faces += polys.size()) > 4096) throw new IOException("Invalid face budget");
                for (var poly : polys) {
                    int size = poly.getAsJsonArray().size();
                    if (size != 3 && size != 4) throw new IOException("Expected triangles or quads");
                }
                var data = new PolyMeshData(mesh, width, height, pivot, false, true, false);
                if (data.getVertexCount() != polys.size() * 4) throw new IOException("Incomplete rigid part");
                out.writeByte(name.length());
                out.write(name.getBytes(StandardCharsets.US_ASCII));
                out.writeShort(polys.size());
                for (int i = 0; i < data.getVertexCount(); i++) {
                    vertex(out, data.bakedX[i], false);
                    vertex(out, data.bakedY[i], false);
                    vertex(out, data.bakedZ[i], false);
                    vertex(out, data.bakedU[i], true);
                    vertex(out, data.bakedV[i], true);
                }
            }
            if (pbr) {
                image(out, manifest.get("normal").getAsString(), 16);
                image(out, manifest.get("specular").getAsString(), 16);
            }
        }
        return bytes.toByteArray();
    }
}
