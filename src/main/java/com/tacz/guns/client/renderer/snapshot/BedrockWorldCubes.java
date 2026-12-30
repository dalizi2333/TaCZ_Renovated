package com.tacz.guns.client.renderer.snapshot;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.tacz.guns.GunMod;
import com.tacz.guns.client.model.bedrock.BedrockCube;
import com.tacz.guns.client.model.bedrock.BedrockCubeBox;
import com.tacz.guns.client.model.bedrock.BedrockCubePerFace;
import com.tacz.guns.client.model.bedrock.IlluminatedMaterials;
import com.tacz.guns.client.model.bedrock.StaticGunCube;
import com.tacz.guns.client.renderer.snapshot.BedrockRenderSnapshot.DrawCommand;
import dev.engine_room.flywheel.backend.actor.ActorMesh;
import dev.engine_room.flywheel.backend.actor.ActorPose;
import dev.engine_room.flywheel.backend.actor.ActorRenderer;
import dev.engine_room.flywheel.lib.util.ShadersModHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.AddClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.GameShuttingDownEvent;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Only the stock gun's solid world body. Functional nodes, scopes, hand, GUI, custom materials
 * and Iris keep their original submitters. Cache cube identities in draw order, never a frozen
 * pose, an item, the currently selected texture or a replacement/session model.
 */
@EventBusSubscriber(modid = GunMod.MOD_ID, value = Dist.CLIENT)
public final class BedrockWorldCubes {
    private static final String MODE = System.getProperty("tacz.aic.cubes", "auto");
    private static final boolean FORCE = "true".equalsIgnoreCase(MODE);
    private static final boolean AUTO = "auto".equalsIgnoreCase(MODE);
    // Conservative crossover between the measured 1,800 and 5,076 vertex cases. Not a mesh limit.
    private static final int AUTO_VERTICES = 4096;
    private static final long BUDGET = 64L << 20;
    private static final int MAX_LAYOUTS = 128;
    private static final Map<List<List<BedrockCube>>, Geometry> MESHES = new HashMap<>();
    private static final ActorPose PALETTE = new ActorPose();
    private static ActorRenderer renderer;
    private static boolean world, disabled;
    private static Level level;
    private static long frame, uploads, releases, bytes, resident, draws, vertices, third, ground, host;

    private BedrockWorldCubes() {}

    @SubscribeEvent
    public static void reload(AddClientReloadListenersEvent event) {
        event.addListener(Identifier.fromNamespaceAndPath("tacz_aic", "world_cubes"),
                (PreparableReloadListener) (state, worker, barrier, game) ->
                        barrier.wait(Boolean.TRUE).thenRunAsync(BedrockWorldCubes::clear, game));
    }

    @SubscribeEvent
    public static void shutdown(GameShuttingDownEvent event) {
        clear();
        level = null;
    }

    @SubscribeEvent
    public static void beginFrame(RenderFrameEvent.Pre event) {
        world = false;
        frame++;
        Level next = Minecraft.getInstance().level;
        if (next != level) {
            clear();
            level = next;
        }
        if (frame % 60 == 0) {
            MESHES.values().removeIf(entry -> {
                if (frame - entry.seen <= 180) return false;
                entry.close();
                return true;
            });
        }
    }

    @SubscribeEvent
    public static void beginWorld(RenderLevelStageEvent.AfterOpaqueBlocks event) {
        world = !ShadersModHelper.isShaderPackInUse();
    }

    @SubscribeEvent
    public static void endWorld(RenderLevelStageEvent.AfterOpaqueFeatures event) {
        world = false;
    }

    private static void clear() {
        world = disabled = false;
        MESHES.values().forEach(Geometry::close);
        MESHES.clear();
        if (renderer != null) renderer.close();
        renderer = null;
    }

    public record Stats(long uploads, long releases, long uploadedBytes, long residentBytes, long draws,
                        long vertices, long thirdPerson, long ground, long host) {}

    public static Stats stats() {
        return new Stats(uploads, releases, bytes, resident, draws, vertices, third, ground, host);
    }

    /** Per external model. Learn the first visible shape once, after attachment visibility is resolved. */
    public static final class Plan {
        private boolean eligible, inspected, fold;

        public Plan(boolean lod) {
            eligible = FORCE || AUTO && !lod;
        }

        public boolean candidate(RenderType type) {
            return eligible && !disabled && type.pipeline() == RenderPipelines.ENTITY_CUTOUT
                    && !ShadersModHelper.isShaderPackInUse();
        }

        public boolean fold() {
            return fold;
        }

        public boolean accept(BedrockRenderSnapshot snapshot) {
            if (inspected || !eligible) return eligible;
            var commands = snapshot.commands();
            int parts = 0;
            long vertices = 0;
            for (var command : commands) {
                long start = vertices;
                for (var cube : command.cubes()) {
                    if (cube.getClass() != BedrockCubeBox.class && cube.getClass() != BedrockCubePerFace.class) {
                        eligible = false;
                        return false;
                    }
                    for (var face : cube.getPolygons()) if (face.isPresent()) vertices += 4;
                }
                if (vertices != start) parts++;
            }
            if (vertices == 0) return false;
            inspected = true;
            eligible = FORCE || vertices >= AUTO_VERTICES;
            fold = eligible && parts > ActorPose.pageCapacity();
            // The current snapshot is still uncompressed. Draw it normally once rather than
            // uploading a second (raw) layout that the next submission would immediately retire.
            return eligible && !fold;
        }
    }

    public static boolean worldContext(ItemDisplayContext context) {
        return context == ItemDisplayContext.GROUND || context == ItemDisplayContext.THIRD_PERSON_LEFT_HAND
                || context == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
    }

    static void write(BedrockRenderSnapshot snapshot, List<DrawCommand> commands, ItemDisplayContext context,
                      RenderType type, VertexConsumer out, boolean accepted) {
        if ((AUTO || FORCE) && accepted && world && !disabled && !commands.isEmpty() && type.pipeline() == RenderPipelines.ENTITY_CUTOUT
                && draw(commands, type)) {
            if (context == ItemDisplayContext.GROUND) ground++;
            else third++;
            return;
        }
        host++;
        snapshot.write(out);
    }

    private static boolean draw(List<DrawCommand> commands, RenderType type) {
        Identifier texture;
        Geometry geometry;
        try {
            texture = IlluminatedMaterials.bodyTexture(type);
            if (texture == null) return false;
            if (renderer == null) renderer = new ActorRenderer();
            if (!renderer.supports(type.pipeline())) return false;
            // A visibility/attachment change can alter both membership and ordering. The builtin
            // cube types retain identity equality and DrawCommand already owns immutable lists.
            var key = new ArrayList<List<BedrockCube>>(commands.size());
            for (var command : commands) key.add(command.cubes());
            geometry = MESHES.get(key);
            if (geometry == null) {
                if (MESHES.size() >= MAX_LAYOUTS) return false;
                geometry = create(key);
                if (geometry == null) return false;
                MESHES.put(key, geometry);
            }
        } catch (RuntimeException failure) {
            disabled = true;
            GunMod.LOGGER.warn("World cube upload unavailable. Using TaCZ until reload.", failure);
            return false;
        }

        var base = commands.getFirst();
        PALETTE.reset(geometry.indices.length, base.red(), base.green(), base.blue(), base.alpha(),
                base.light(), base.overlay());
        for (int slot = 0; slot < geometry.indices.length; slot++) {
            var command = commands.get(geometry.indices[slot]);
            PALETTE.set(slot, command.pose(), command.normal(), command.light());
            PALETTE.show(slot);
        }
        // No host retry once a GPU page can have reached the target.
        geometry.seen = frame;
        draws += renderer.draw(geometry.mesh, PALETTE, frame, type.pipeline(),
                Minecraft.getInstance().getTextureManager().getTexture(texture));
        vertices += geometry.mesh.vertexCount();
        return true;
    }

    private static Geometry create(List<List<BedrockCube>> parts) {
        int[] index = new int[parts.size()];
        int[] counts = new int[parts.size()];
        long total = 0;
        int size = 0;
        for (int i = 0; i < parts.size(); i++) {
            int count = 0;
            for (var cube : parts.get(i)) {
                if (cube instanceof StaticGunCube rotated) {
                    count = Math.addExact(count, rotated.vertexCount());
                    continue;
                }
                if (cube.getClass() != BedrockCubeBox.class && cube.getClass() != BedrockCubePerFace.class) return null;
                for (var face : cube.getPolygons()) {
                    if (!face.isPresent()) continue;
                    if (face.vertices.length != 4) return null;
                    count = Math.addExact(count, 4);
                }
            }
            // Missing face UVs can make a whole command empty. Preserve its child transforms.
            if (count == 0) continue;
            index[size] = i;
            counts[size++] = count;
            total += count;
        }
        if (size == 0 || total * DefaultVertexFormat.ENTITY.getVertexSize() > BUDGET - resident) return null;
        var mesh = new ActorMesh(Arrays.copyOf(counts, size), (slot, out) -> {
            for (var cube : parts.get(index[slot])) {
                for (var face : cube.getPolygons()) {
                    if (!face.isPresent()) continue;
                    var n = face.normal;
                    for (var vertex : face.vertices) {
                        var p = vertex.pos;
                        out.vertex(p.x / 16f, p.y / 16f, p.z / 16f, -1, vertex.u, vertex.v, n.x, n.y, n.z);
                    }
                }
            }
        });
        return new Geometry(mesh, Arrays.copyOf(index, size));
    }

    private static final class Geometry implements AutoCloseable {
        private final ActorMesh mesh;
        private final int[] indices;
        private long seen;

        Geometry(ActorMesh mesh, int[] indices) {
            this.mesh = mesh;
            this.indices = indices;
            uploads++;
            bytes += mesh.vertexBytes();
            resident += mesh.vertexBytes();
        }

        @Override
        public void close() {
            mesh.close();
            releases++;
            resident -= mesh.vertexBytes();
        }
    }
}
