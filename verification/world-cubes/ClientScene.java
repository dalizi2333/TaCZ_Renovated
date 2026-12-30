package dev.engine_room.flywheel.actorcheck;

import com.mojang.blaze3d.opengl.GlStateManager;
import com.mojang.blaze3d.opengl.GlTexture;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.client.model.BedrockGunModel;
import com.tacz.guns.client.renderer.snapshot.BedrockRenderSnapshot;
import com.tacz.guns.client.renderer.snapshot.BedrockWorldCubes;
import dev.engine_room.flywheel.api.backend.Backend;
import dev.engine_room.flywheel.api.backend.BackendManager;
import dev.engine_room.flywheel.lib.util.ShadersModHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

import java.util.Arrays;

import static dev.engine_room.flywheel.actorcheck.Control.*;
import static org.lwjgl.opengl.GL33C.*;

/** Fixed poses, one shared material, paired CPU submissions and asynchronous GL timestamps. */
final class ClientScene {
    private static final int WARM = 32, SAMPLES = 120, RING = 8;
    private record Case(int size, boolean lod) {}
    private static final Case[] CASES = Boolean.getBoolean("cubes.reverse")
            ? new Case[]{new Case(4, true), new Case(1, true), new Case(4, false), new Case(1, false)}
            : new Case[]{new Case(1, false), new Case(4, false), new Case(1, true), new Case(4, true)};
    private static final ItemDisplayContext CONTEXT = ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
    private static final int LIGHT = 0x00800050, OVERLAY = OverlayTexture.NO_OVERLAY;

    private final int[][] queries = new int[2][2 * RING];
    private final long[][] cpu = new long[2][SAMPLES], gpu = new long[2][SAMPLES];
    private ByteBufferBuilder arena;
    private MultiBufferSource.BufferSource source;
    private TextureTarget target;
    private BedrockRenderSnapshot[] bodies, hostBodies;
    private RenderType type;
    private int test, step = -WARM, frames, coverage, changes, depthChanges, checks, alphaChanges;
    private long error, componentCount, drawCount, vertexCount;
    private float maxDepth;
    private Throwable failure;
    private boolean ready, done, captured;
    private ArmorStand actor;

    boolean frame(Minecraft mc) throws Throwable {
        if (failure != null) throw failure;
        if (!has("cubes.ready")) return false;
        check(++frames < 2000, "Timed out step=" + step + " stats=" + BedrockWorldCubes.stats());
        mc.options.hideGui = true;
        if (!ready) {
            if (frames < 50) return false;
            var stands = mc.level.getEntitiesOfClass(ArmorStand.class, mc.player.getBoundingBox().inflate(8));
            if (stands.isEmpty()) return false;
            actor = stands.getFirst();
            var stats = BedrockWorldCubes.stats();
            if (stats.ground() < 10 || stats.thirdPerson() < 10) {
                if (frames % 60 == 0) LOG.info("ACTOR_CUBE_WAIT {}", stats);
                return false;
            }
            if (!captured) {
                ActorViewer.capture(mc, "cube-world");
                captured = true;
            }
            if (!has("captured.cube-world")) return false;
            String backend = Backend.REGISTRY.getIdOrThrow(BackendManager.currentBackend()).toString();
            check(backend.equals("flywheel:indirect") && !ShadersModHelper.isShaderPackInUse(), "Backend " + backend);
            LOG.info("ACTOR_CUBE_BASE renderer={} backend={} stats={}", glGetString(GL_RENDERER), backend, stats);
            var dropped = mc.level.getEntitiesOfClass(ItemEntity.class, mc.player.getBoundingBox().inflate(8))
                    .stream().filter(e -> e.getItem().is(actor.getMainHandItem().getItem())).findFirst().orElseThrow();
            var itemState = new ItemStackRenderState();
            mc.getItemModelResolver().updateForNonLiving(itemState, dropped.getItem(), ItemDisplayContext.GROUND, dropped);
            var box = itemState.getModelBoundingBox();
            LOG.info("ACTOR_CUBE_GROUND y={} bottom={} top={} offsetWithoutBob={}",
                    dropped.getY(), box.minY, box.maxY, 0.0625 - box.minY);
            check(box.minY == -3.0 / 16.0 && box.maxY == 3.0 / 16.0
                    && box.minX == -0.5 && box.maxX == 0.5 && box.minZ == -0.5 && box.maxZ == 0.5,
                    "Bad ground gun extents " + box);
            ready = true;
        }
        if (!done) return false;
        var stats = BedrockWorldCubes.stats();
        if (stats.releases() != stats.uploads()) return false;
        check(stats.residentBytes() == 0 && stats.uploads() > 0, "GPU lifetime " + stats);
        LOG.info("ACTOR_CUBE_RELEASE {}", stats);
        return true;
    }

    private static PoseStack pose(float x, float y, float scale) {
        var pose = new PoseStack();
        pose.translate(x, y, -2.5f);
        pose.scale(scale, scale, scale);
        pose.mulPose(Axis.YP.rotationDegrees(71));
        pose.mulPose(Axis.XP.rotationDegrees(9));
        return pose;
    }

    private BedrockRenderSnapshot capture(BedrockGunModel model, float x, float y, float scale) {
        return BedrockRenderSnapshot.capture(model, pose(x, y, scale), CONTEXT, LIGHT, OVERLAY, 1, 1, 1, 1);
    }

    private void setup() {
        var stack = actor.getMainHandItem();
        var display = TimelessAPI.getGunDisplay(stack).orElseThrow();
        var high = display.getExternalModel(false);
        // getExternalModel(true) may return the high model while the LOD is being baked.
        var low = display.getLodModel();
        check(high != null && low != null && high.getLeft() != low.getLeft(), "Require both detail levels");
        var rig = CASES[test].lod() ? low : high;
        check(rig.getLeft().getClass() == BedrockGunModel.class
                || rig.getLeft() instanceof cn.sh1rocu.tacz.compat.meshloader.model.TaczPolyMeshGunModel mesh
                && !mesh.hasPolyMesh(), "Expected a cube-only gun " + rig.getLeft().getClass());
        var model = rig.getLeft();
        type = RenderTypes.entityCutout(rig.getRight());
        // Resolve TaCZ visibility and functional nodes once. Neither side repeats extraction.
        model.submit(new PoseStack(), stack, CONTEXT, new SubmitNodeStorage(), type, rig.getRight(), LIGHT, OVERLAY);
        float[] bounds = {Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
        capture(model, 0, 0, 1).extendOcularBounds(new Matrix4f(), bounds);
        float size = 1.33f / Math.max(bounds[2] - bounds[0], bounds[3] - bounds[1]);
        float x = -size * (bounds[2] + bounds[0]) * 0.5f;
        float y = -size * (bounds[3] + bounds[1]) * 0.5f;
        check(Float.isFinite(size) && size > 0, "Bad projection bounds");
        var plan = new BedrockWorldCubes.Plan(CASES[test].lod());
        plan.accept(capture(model, x, y, size));
        check(plan.candidate(type), "Use -Dtacz.aic.cubes=true to compare both detail levels");
        bodies = new BedrockRenderSnapshot[CASES[test].size()];
        hostBodies = new BedrockRenderSnapshot[bodies.length];
        for (int i = 0; i < bodies.length; i++) {
            float dx = bodies.length == 1 ? 0 : ((i & 1) == 0 ? -.85f : .85f);
            float dy = bodies.length == 1 ? 0 : (i < 2 ? -.70f : .70f);
            hostBodies[i] = capture(model, x + dx, y + dy, size);
            bodies[i] = BedrockRenderSnapshot.capture(model, pose(x + dx, y + dy, size), CONTEXT, LIGHT, OVERLAY,
                    1, 1, 1, 1, plan.fold());
            check(plan.accept(bodies[i]), "Benchmark plan refused");
        }
        if (target == null) {
            var main = Minecraft.getInstance().getMainRenderTarget();
            target = new TextureTarget("TaCZ cube replay", main.width, main.height, true);
            arena = new ByteBufferBuilder(4 << 20);
            source = MultiBufferSource.immediate(arena);
            for (var pair : queries) glGenQueries(pair);
        }
        coverage = changes = depthChanges = alphaChanges = checks = 0;
        maxDepth = 0;
        error = componentCount = 0;
        step = -WARM;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void draw(RenderLevelStageEvent.AfterOpaqueFeatures event) {
        if (!ready || done || failure != null) return;
        int draw = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        int read = glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
        var color = RenderSystem.outputColorTextureOverride;
        var depth = RenderSystem.outputDepthTextureOverride;
        var stack = RenderSystem.getModelViewStack();
        stack.pushMatrix().identity();
        try {
            if (bodies == null) setup();
            RenderSystem.outputColorTextureOverride = target.getColorTextureView();
            RenderSystem.outputDepthTextureOverride = target.getDepthTextureView();
            pair();
        } catch (Throwable issue) {
            failure = issue;
        } finally {
            stack.popMatrix();
            RenderSystem.outputColorTextureOverride = color;
            RenderSystem.outputDepthTextureOverride = depth;
            GlStateManager._glBindFramebuffer(GL_DRAW_FRAMEBUFFER, draw);
            GlStateManager._glBindFramebuffer(GL_READ_FRAMEBUFFER, read);
            if (done || failure != null) {
                for (var ids : queries) glDeleteQueries(ids);
                if (arena != null) arena.close();
                if (target != null) target.destroyBuffers();
            }
        }
    }

    private void replay(boolean accelerated) {
        for (var snapshot : accelerated ? bodies : hostBodies) {
            var out = source.getBuffer(type);
            if (accelerated) snapshot.writeWorldGun(CONTEXT, type, out, true);
            else snapshot.write(out);
        }
        source.endBatch();
    }

    private void pair() {
        if (step >= RING) collect(step - RING);
        int[] beforeColors = null, beforeDepth = null;
        for (int order = 0; order < 2; order++) {
            int side = order ^ (step & 1);
            var previous = BedrockWorldCubes.stats();
            RenderSystem.getDevice().createCommandEncoder().clearColorAndDepthTextures(
                    target.getColorTexture(), 0, target.getDepthTexture(), 1);
            if (step < 0) {
                replay(side != 0);
            } else {
                int slot = 2 * (step % RING);
                glQueryCounter(queries[side][slot], GL_TIMESTAMP);
                long start = System.nanoTime();
                replay(side != 0);
                cpu[side][step] = System.nanoTime() - start;
                glQueryCounter(queries[side][slot + 1], GL_TIMESTAMP);
            }
            var after = BedrockWorldCubes.stats();
            check(after.host() == previous.host() && after.thirdPerson() - previous.thirdPerson() == side * bodies.length,
                    "Fallback or double submit " + after);
            if (step >= 0) check(after.uploads() == previous.uploads(), "Geometry uploaded in steady state");
            if (side == 1) {
                drawCount = after.draws() - previous.draws();
                vertexCount = after.vertices() - previous.vertices();
                check(vertexCount > 0 && drawCount >= bodies.length, "Missing GPU geometry");
            }
            if (step == -1 || step == SAMPLES - 1 || step >= 0 && step % 24 == 0) {
                var rgba = read(false);
                var depth = read(true);
                if (order == 0) {
                    beforeColors = rgba;
                    beforeDepth = depth;
                } else compare(beforeColors, beforeDepth, rgba, depth);
            }
        }
        if (++step < SAMPLES) return;
        for (int i = SAMPLES - RING; i < SAMPLES; i++) collect(i);
        LOG.info("ACTOR_CUBE_BENCH model={} lod={} size={} resolution={}x{} pairs={} checks={} pixels={} colorDiff={} alphaDiff={} "
                        + "depthDiff={} maxDepthDelta={} mae={} hostDraws=1 gpuDraws={} vertices={} hostVertexBytes={} "
                        + "liveVertexBytes={} cpuNs={} gpuNs={} cpuDelta={} gpuDelta={}",
                System.getProperty("cubes.model", "tacz:glock_17"), CASES[test].lod(),
                bodies.length, target.width, target.height, SAMPLES, checks, coverage, changes, alphaChanges,
                depthChanges, maxDepth, (double) error / componentCount, drawCount, vertexCount,
                vertexCount * DefaultVertexFormat.ENTITY.getVertexSize(), BedrockWorldCubes.stats().residentBytes(),
                stats(cpu), stats(gpu), delta(cpu), delta(gpu));
        check(coverage > 256 * bodies.length, "Empty render");
        check(alphaChanges <= checks * 4 && maxDepth < 0.001f && error < 2 * componentCount, "Appearance drift");
        bodies = hostBodies = null;
        if (++test == CASES.length) {
            done = true;
            actor = null;
            signal("cubes.release");
        }
    }

    private int[] read(boolean depth) {
        int old = glGetInteger(GL_TEXTURE_BINDING_2D);
        int[] pixels = new int[target.width * target.height];
        try {
            var image = depth ? target.getDepthTexture() : target.getColorTexture();
            glBindTexture(GL_TEXTURE_2D, ((GlTexture) image).glId());
            glGetTexImage(GL_TEXTURE_2D, 0, depth ? GL_DEPTH_COMPONENT : GL_RGBA, depth ? GL_FLOAT : GL_UNSIGNED_BYTE, pixels);
            return pixels;
        } finally {
            glBindTexture(GL_TEXTURE_2D, old);
        }
    }

    private void compare(int[] a, int[] za, int[] b, int[] zb) {
        int visible = 0;
        for (int i = 0; i < a.length; i++) {
            if ((a[i] | b[i]) == 0) continue;
            visible++;
            if (a[i] != b[i]) changes++;
            if ((a[i] >>> 24) != (b[i] >>> 24)) alphaChanges++;
            if (za[i] != zb[i]) {
                depthChanges++;
                maxDepth = Math.max(maxDepth, Math.abs(Float.intBitsToFloat(za[i]) - Float.intBitsToFloat(zb[i])));
            }
            for (int channel = 0; channel < 24; channel += 8) {
                error += Math.abs((a[i] >>> channel & 255) - (b[i] >>> channel & 255));
            }
        }
        componentCount += 3L * visible;
        coverage = checks == 0 ? visible : Math.min(coverage, visible);
        checks++;
    }

    private void collect(int i) {
        for (int side = 0; side < 2; side++) {
            int slot = 2 * (i % RING);
            long end = glGetQueryObjectui64(queries[side][slot + 1], GL_QUERY_RESULT);
            gpu[side][i] = end - glGetQueryObjectui64(queries[side][slot], GL_QUERY_RESULT);
            check(cpu[side][i] > 0 && gpu[side][i] > 0, "Bad time");
        }
    }

    private static String stats(long[][] timings) {
        return "host/" + percentiles(timings[0].clone()) + ",flywheel/" + percentiles(timings[1].clone());
    }

    private static String percentiles(long[] values) {
        Arrays.sort(values);
        return values[SAMPLES / 2] + "/" + values[(SAMPLES * 95 - 1) / 100];
    }

    private static long delta(long[][] timings) {
        long[] values = new long[SAMPLES];
        for (int i = 0; i < SAMPLES; i++) values[i] = timings[1][i] - timings[0][i];
        Arrays.sort(values);
        return values[SAMPLES / 2];
    }
}
