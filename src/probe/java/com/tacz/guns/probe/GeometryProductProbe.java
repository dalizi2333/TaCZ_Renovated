package com.tacz.guns.probe;

import com.google.gson.Gson;
import com.tacz.guns.client.resource.ClientAssetsManager;
import com.tacz.guns.client.resource.pojo.model.BedrockModelPOJO;
import com.tacz.guns.client.resource.pojo.model.ModelBinary;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;

/** Exercise the actual host Gson adapters including the distinction between inherited and explicit mirror. */
final class GeometryProductProbe {
    private GeometryProductProbe() {}

    static void verify() {
        try {
            roundTrip("""
                    {"format_version":"1.12.0","minecraft:geometry":[{"description":{"identifier":"geometry.test",
                        "texture_width":64,"texture_height":32,"visible_bounds_offset":[0,1.25,0]},
                      "bones":[{"name":"root","pivot":[0,1,0],"mirror":true,"cubes":[
                        {"origin":[-2.5,1,0],"inflate":0.01,"size":[2,3,1],"uv":[2,9]},
                        {"origin":[1,2,3],"size":[1,2,3],"pivot":[3,2,0],"rotation":[0,35,-20],"mirror":false,
                         "uv":{"north":{"uv":[4,7],"uv_size":[2,-3]},"down":{"uv":[-4,7],"uv_size":[1,3]}}}]},
                       {"name":"child","parent":"root","rotation":[-2,0,1],"pivot":[0,0,0]}]},
                       {"description":{"identifier":"geometry.empty"},"bones":[]}]}
                    """);
            roundTrip("""
                    {"format_version":"1.10.0","geometry.model":{"texturewidth":32,"textureheight":64,
                       "visible_bounds_height":4,"visible_bounds_width":2,"visible_bounds_offset":[0,1,2],
                       "bones":[{"name":"legacy","pivot":[1,2,3],"cubes":[{"origin":[1,2,3],"size":[1,1,1],
                       "mirror":true,"uv":[9,7]}]}]}}
                    """);
        } catch (IOException failure) {
            throw new IllegalStateException("TaCZ local geometry product", failure);
        }
    }

    private static void roundTrip(String json) throws IOException {
        var expected = ClientAssetsManager.GSON.fromJson(json, BedrockModelPOJO.class);
        var bytes = ModelBinary.encode(expected);
        var actual = ModelBinary.decode(bytes);
        var fields = new Gson();
        if (!fields.toJsonTree(expected).equals(fields.toJsonTree(actual)) || !Arrays.equals(bytes, ModelBinary.encode(actual)))
            throw new AssertionError("Lossy Bedrock data");
        if (actual.getGeometryModelNew() != null) {
            expected.getGeometryModelNew().deco();
            var cubes = actual.getGeometryModelNew().deco().getBones().getFirst().getCubes();
            if (!cubes.getFirst().isMirror() || cubes.getLast().isMirror() || !cubes.getLast().isHasMirror()
                    || cubes.getLast().getFaceUv() == null || !fields.toJsonTree(expected).equals(fields.toJsonTree(actual)))
                throw new AssertionError("Per-face UV or mirror override changed");
            if (ModelBinary.decode(bytes).getGeometryModelNew().getBones().getFirst().getCubes().getFirst().isMirror())
                throw new AssertionError("Mutated host cube leaked into the cache");
        }
        reject(Arrays.copyOf(bytes, bytes.length - 1));
        reject(Arrays.copyOf(bytes, bytes.length + 1));
        // The legacy fixture ends with a null modern geometry list.
        if (actual.getGeometryModelLegacy() != null) {
            ByteBuffer.wrap(bytes).putInt(bytes.length - Integer.BYTES, Integer.MAX_VALUE);
            reject(bytes);
        }
    }

    private static void reject(byte[] invalid) {
        try {
            ModelBinary.decode(invalid);
            throw new AssertionError("Accepted damaged geometry");
        } catch (IOException expected) {
            // Expected.
        }
    }
}
