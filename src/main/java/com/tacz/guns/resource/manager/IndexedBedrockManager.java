package com.tacz.guns.resource.manager;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.tacz.guns.GunMod;
import com.tacz.guns.client.resource.pojo.model.BedrockModelPOJO;
import com.tacz.guns.client.resource.pojo.model.ModelBinary;
import cn.sh1rocu.tacz.compat.meshloader.core.PolyMesh;
import cn.sh1rocu.tacz.compat.meshloader.core.PolyMeshModel;
import cn.sh1rocu.tacz.compat.meshloader.core.PolyMeshSupport;
import com.tacz.guns.util.ResourceScanner;
import dev.engine_room.flywheel.api.database.PackIndex;
import dev.engine_room.flywheel.api.database.PackSource;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.fml.loading.FMLPaths;
import org.jetbrains.annotations.NotNull;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Optional companion. No received skin data, network resource packs, scripts or gameplay indexes. */
public final class IndexedBedrockManager extends LazyJsonDataManager<BedrockModelPOJO> {
    private static final long MAX_LIBRARY = 96L << 20;
    private static final int MAGIC = 0x54475031;
    private volatile Map<String, Product> active = Map.of();

    public IndexedBedrockManager(Gson gson) {
        super(BedrockModelPOJO.class, gson, "geo_models", "BedrockModelLoader",
                id -> GunMod.MOD_ID.equals(id.getNamespace()));
    }

    @Override
    protected @NotNull PreparedResult<BedrockModelPOJO> prepare(ResourceManager manager, ProfilerFiller profiler) {
        Map<Identifier, Identifier> paths = ResourceScanner.scanDirectoryResources(manager, getFileToIdConverter());
        try {
            return prepareLocal(manager, paths);
        } catch (IOException | RuntimeException | LinkageError failure) {
            GunMod.LOGGER.warn("TaCZ render index unavailable, using the regular model loader", failure);
            var fallback = prepareEntries(manager, paths);
            return new PreparedResult<>(fallback.entries(), fallback.allResourceIds(), () -> publish(Map.of()));
        }
    }

    private PreparedResult<BedrockModelPOJO> prepareLocal(ResourceManager manager, Map<Identifier, Identifier> paths)
            throws IOException {
        var sources = new ArrayList<PackSource>();
        var uncached = new HashMap<Identifier, Identifier>();
        String parser = PolyMesh.parserVersion();
        for (var entry : paths.entrySet()) {
            Identifier path = entry.getValue();
            var resource = manager.getResource(path).orElseThrow(() -> new IOException("Missing selected geometry"));
            var origin = resource.source().location().source();
            if (origin != net.minecraft.server.packs.repository.PackSource.BUILT_IN
                    && origin != net.minecraft.server.packs.repository.PackSource.DEFAULT) {
                uncached.put(entry.getKey(), path);
                continue;
            }
            var source = new PackSource(path.toString(), parser, "tacz-geometry-1",
                    Map.of("geometry", resource::open), () -> compile(resource, parser));
            sources.add(source);
        }
        var fallback = prepareEntries(manager, uncached);
        var index = new PackIndex(FMLPaths.GAMEDIR.get(), "tacz_geometry", "client");
        var library = index.prepare(sources, MAX_LIBRARY, Product::decode);
        GunMod.LOGGER.info("TaCZ local render index {} bytes={} uncached={}",
                library.snapshot().summary(), library.encodedBytes(), uncached.size());
        return new PreparedResult<>(fallback.entries(), Set.copyOf(paths.keySet()), () -> publish(library.products()));
    }

    private void publish(Map<String, Product> products) {
        active = products;
        PolyMeshSupport.setCompiled(path -> {
            Product p = products.get(path.toString());
            return p == null ? null : p.meshes;
        });
    }

    @Override
    public BedrockModelPOJO getData(Identifier id) {
        if (id == null) return null;
        var product = active.get(PolyMeshSupport.toGeoPath(id).toString());
        if (product == null) return super.getData(id);
        // deco() mutates cube mirrors. Give each host model its own short-lived copy and keep
        // only the compact typed fields in the shared library, never a second Gson tree.
        try {
            return ModelBinary.decode(product.bedrock);
        } catch (IOException failure) {
            GunMod.LOGGER.error("Cannot decode indexed Bedrock geometry {}", id, failure);
            return null;
        }
    }

    private byte[] compile(Resource resource, String parser) throws IOException {
        JsonObject json;
        try (var reader = resource.openAsReader()) {
            json = getGson().fromJson(reader, JsonObject.class);
        }
        byte[] bedrock = ModelBinary.encode(getGson().fromJson(json, BedrockModelPOJO.class));
        var meshes = PolyMeshModel.parseMeshMapFromJson(json);
        if (!parser.equals(PolyMesh.parserVersion())) throw new IOException("Mesh options changed during reload");
        var output = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(output)) {
            out.writeInt(MAGIC);
            out.writeInt(bedrock.length);
            out.write(bedrock);
            out.writeInt(meshes.size());
            for (var part : new TreeMap<>(meshes).entrySet()) {
                out.writeUTF(part.getKey());
                out.writeInt(part.getValue().size());
                for (PolyMesh mesh : part.getValue()) mesh.writeProduct(out);
            }
        }
        return output.toByteArray();
    }

    private record Product(byte[] bedrock, Map<String, List<PolyMesh>> meshes) {
        static Product decode(byte[] data) throws IOException {
            var in = new DataInputStream(new ByteArrayInputStream(data));
            if (in.readInt() != MAGIC) throw new IOException("Invalid TaCZ render product");
            int size = in.readInt();
            if (size < 1 || size > in.available()) throw new IOException("Invalid Bedrock product length");
            var fields = in.readNBytes(size);
            int count = in.readInt();
            if (count < 0 || count > 65536) throw new IOException("Invalid mesh part count");
            Map<String, List<PolyMesh>> meshes = new HashMap<>();
            for (int i = 0; i < count; i++) {
                String name = in.readUTF();
                int parts = in.readInt();
                if (parts < 1 || parts > 65536 || meshes.containsKey(name))
                    throw new IOException("Invalid mesh group");
                var values = new ArrayList<PolyMesh>();
                for (int p = 0; p < parts; p++) values.add(PolyMesh.readProduct(in));
                meshes.put(name, List.copyOf(values));
            }
            if (in.available() != 0) throw new IOException("Trailing mesh product data");
            return new Product(fields, Map.copyOf(meshes));
        }
    }
}
