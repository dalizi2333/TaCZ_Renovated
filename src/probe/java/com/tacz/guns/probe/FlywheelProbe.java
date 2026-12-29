package com.tacz.guns.probe;

import com.mojang.blaze3d.opengl.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.tacz.guns.GunMod;
import com.tacz.guns.client.renderer.item.ItemSkins;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import cn.sh1rocu.tacz.compat.meshloader.render.PolyMeshGpuRenderer;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.resources.Identifier;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.GameShuttingDownEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Development-only test of the real first-person draw, including resource replacement. */
@EventBusSubscriber(modid = GunMod.MOD_ID, value = Dist.CLIENT)
public final class FlywheelProbe implements PolyMeshGpuRenderer.DrawObserver {
    private static final Logger LOG = LoggerFactory.getLogger("TaCZ renderer probe");
    private static final Identifier GEAR = Identifier.fromNamespaceAndPath("fwprobe", "gear");
    private static final int SETTLE_TICKS = 55;
    private final ProbeTimer timer = Boolean.getBoolean("tacz.flywheel.measure") ? new ProbeTimer() : null;
    private final int samples = timer == null ? 60 : ProbeTimer.SAMPLES;

    @SubscribeEvent
    public static void setup(FMLClientSetupEvent event) {
        String mode = System.getProperty("tacz.flywheel.probe", "");
        if (mode.isEmpty() || FMLEnvironment.isProduction()) return;
        event.enqueueWork(() -> { new FlywheelProbe(mode); });
    }

    private final String mode;
    private final GunWardrobeProbe wardrobe = GunWardrobeProbe.open();
    private final boolean expectFlywheel;
    private final int originalVertices;
    private int expectedVertices;
    private final boolean registry = Boolean.parseBoolean(System.getenv("FW_PROBE_REGISTRY"));
    private final int skinPort = Integer.getInteger("tacz.flywheel.port", 0);
    private final boolean modelProbe = registry || skinPort != 0;
    private final boolean autoSkin = registry || System.getProperty("flywheel.skin.demo.port") != null;
    private boolean restored;
    private boolean registryRecovered;
    private boolean reconnected;
    private String world = "tacz-probe-" + UUID.randomUUID();
    private long startedAt = System.nanoTime();
    private boolean started;
    private final boolean session = Boolean.getBoolean("tacz.flywheel.skins");
    private static FlywheelProbe activeSession;
    private int iconDraws;
    private int identities;

    public static void atlas(net.minecraft.client.renderer.item.ItemStackRenderState state, boolean redraw) {
        if (activeSession == null || !(state instanceof net.minecraft.client.renderer.item.TrackingItemStackRenderState tracked)
                || !(tracked.getModelIdentity() instanceof java.util.List<?> elements)) return;
        for (var element : elements) {
            if (element instanceof java.util.List<?> key && key.contains(GEAR)) {
                if (redraw) activeSession.iconDraws++;
                else activeSession.identities++;
                return;
            }
        }
    }
    private int iconHitFrames;
    private int skinStep;
    private boolean finished;
    private CameraType initialCamera;
    private boolean initialHidden;
    private CompletableFuture<Void> installed;
    private CompletableFuture<Void> reload;
    private CompletableFuture<Void> screenshot;
    private boolean reloaded;
    private int ticks;
    private boolean measuring;
    private int frames;
    private int warmUploads;
    private long warmVertices;
    private int warmOtherUploads;
    private int uploads;
    private int draws;
    private int otherDraws;
    private int vertices;
    private int totalDraws;
    private int minDraws = Integer.MAX_VALUE;
    private int maxDraws;

    private FlywheelProbe(String mode) {
        GeometryProductProbe.verify();
        LOG.info("TACZ_GEOMETRY_PRODUCT_PASS modern=true legacy=true mirrors=true");
        this.mode = mode;
        if (!mode.equals("tml") && !mode.equals("flywheel") && !mode.equals("ranges"))
            throw new IllegalArgumentException("Expected -Dtacz.flywheel.probe=tml|flywheel|ranges");
        expectFlywheel = mode.equals("flywheel");
        int n = Integer.parseInt(System.getProperty("tacz.flywheel.subdivisions", "1"));
        if (n != 1 && n != 4 && n != 16) throw new IllegalArgumentException("Expected subdivision 1, 4 or 16");
        expectedVertices = originalVertices = 264 * n * n;
        if (registry && (skinPort != 0 || System.getenv("FW_PG_HOST") == null))
            throw new IllegalArgumentException("Registry probe requires FW_PG_HOST without a separate demo server");
        if (modelProbe && (!session || !expectFlywheel || Boolean.getBoolean("tacz.flywheel.joint")))
            throw new IllegalArgumentException("Model probe requires Flywheel session mode without peer");

        if (session) activeSession = this;
        PolyMeshGpuRenderer.observer = this;
        var bus = NeoForge.EVENT_BUS;
        bus.addListener(ClientTickEvent.Post.class, this::tick);
        bus.addListener(EventPriority.LOWEST, RenderFrameEvent.Pre.class, this::begin);
        bus.addListener(EventPriority.HIGHEST, RenderFrameEvent.Post.class, this::end);
        bus.addListener(GameShuttingDownEvent.class, event -> restore(Minecraft.getInstance()));
    }

    // The backend can catch draw failures and fall back. Make the assertion at frame end instead.
    @Override
    public void previewDrawn(Identifier key, int vertices) {
        if (wardrobe != null) wardrobe.preview(key, vertices);
    }

    @Override
    public void drawn(boolean flywheel, int vertexCount) {
        if (wardrobe != null && flywheel) wardrobe.hand(vertexCount);
        if (modelProbe && (skinStep == 3 || skinStep == 6) && flywheel && vertexCount == originalVertices
                && ItemSkins.revision(GEAR) == 0) restored = true;
        if (registry && skinStep == 5 && flywheel && vertexCount == expectedVertices
                && ItemSkins.revision(GEAR) > 2) registryRecovered = true;
        if (!measuring) return;
        if (flywheel != expectFlywheel || vertexCount <= 0) {
            otherDraws++;
            return;
        }
        draws++;
        vertices += vertexCount;
    }

    @Override
    public boolean forceRanges() {
        return mode.equals("ranges");
    }

    @Override
    public void uploaded(boolean flywheel, int vertexCount) {
        if (measuring) {
            uploads++;
        } else if (started && screenshot == null) {
            // On reconnection, the host may extract a retained hand before the new equip task.
            // Count from world creation, including all uploads before that task is scheduled.
            if (installed == null) LOG.info("TACZ_EARLY_UPLOAD path={} vertices={}", mode, vertexCount);
            if (flywheel != (expectFlywheel || forceRanges()) || vertexCount <= 0) warmOtherUploads++;
            else {
                warmUploads++;
                warmVertices += vertexCount;
            }
        }
    }

    private void tick(ClientTickEvent.Post event) {
        if (finished) return;
        var mc = Minecraft.getInstance();
        if (System.nanoTime() - startedAt > TimeUnit.SECONDS.toNanos(360)) {
            throw new IllegalStateException("TaCZ probe timed out, world=" + world + " reloaded=" + reloaded
                    + " ticks=" + ticks + " frames=" + frames + " screen=" + mc.screen);
        }
        if (!mc.isGameLoadFinished() || mc.getOverlay() != null) return;
        if (!started && mc.screen instanceof TitleScreen) {
            if (mc.getLevelSource().levelExists(world)) throw new IllegalStateException("Probe world already exists");
            started = true;
            var difficulty = new LevelSettings.DifficultySettings(Difficulty.PEACEFUL, false, false);
            var settings = new LevelSettings(world, GameType.CREATIVE, difficulty, true, WorldDataConfiguration.DEFAULT);
            mc.createWorldOpenFlows().createFreshLevel(world, settings, new WorldOptions(811L, false, false),
                    WorldPresets::createFlatWorldDimensions, mc.screen);
            return;
        }
        if (!started || mc.player == null) return;
        if (wardrobe != null && installed != null) {
            if (!installed.isDone()) return;
            installed.join();
            finished = wardrobe.tick(mc);
            return;
        }
        if (mc.screen != null) return;
        var server = mc.getSingleplayerServer();
        if (server == null || !world.equals(server.getWorldData().getLevelName()))
            throw new IllegalStateException("Unexpected world in TaCZ probe");

        if (installed == null) {
            if (++ticks < 20) return;
            ticks = 0;
            if (session) ProbeSkins.selectTemplate();
            initialCamera = mc.options.getCameraType();
            initialHidden = mc.options.hideGui;
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.options.hideGui = false;
            var id = mc.player.getUUID();
            installed = CompletableFuture.runAsync(() -> {
                var player = server.getPlayerList().getPlayer(id);
                if (player == null) throw new IllegalStateException("Missing probe player");
                var item = GunItemBuilder.create().setId(GEAR).build();
                if (item.isEmpty()) throw new IllegalStateException("Missing display fixture " + GEAR);
                if (wardrobe != null) wardrobe.equip(player, item);
                player.setMainArm(HumanoidArm.RIGHT);
                player.setItemInHand(InteractionHand.MAIN_HAND, item);
                player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
            }, server);
            var device = RenderSystem.getDevice();
            LOG.info("TACZ_PROBE_START path={} device={} GL={} expectedVertices={} world={}",
                    mode, device.getRenderer(), device.getVersion(), expectedVertices, world);
            return;
        }
        if (!installed.isDone()) return;
        installed.join();
        if (reload != null) {
            if (!reload.isDone()) return;
            reload.join();
            reload = null;
        }
        if (session && !reloaded && skinStep < 2) {
            if (autoSkin) {
                if (ItemSkins.revision(GEAR) != 2) return;
                var model = ItemSkins.model(GEAR);
                if (model == null || model.asset.vertexCount() == originalVertices)
                    throw new IllegalStateException("Missing distinct demo model");
                expectedVertices = model.asset.vertexCount();
                ticks = 0;
                skinStep = 2;
                LOG.info("TACZ_LOGIN_MODEL_PASS vertices={}", expectedVertices);
            } else if (skinStep == 0 && ++ticks >= 30) {
                if (ItemSkins.revision(GEAR) != 0) throw new IllegalStateException("Session leaked across connections");
                if (iconDraws == 0) throw new IllegalStateException("Original hotbar icon did not draw");
                iconDraws = 0;
                var id = mc.player.getUUID();
                if (!modelProbe) {
                    installed = CompletableFuture.runAsync(() -> ProbeSkins.send(server.getPlayerList().getPlayer(id), false), server);
                } else {
                    installed = ProbeSkins.fetch(server, id, skinPort).thenAcceptAsync(size -> {
                        if (size == originalVertices) throw new IllegalStateException("Expected a different mesh");
                        expectedVertices = size;
                        LOG.info("TACZ_MODEL_RECEIVED original={} replacement={}", originalVertices, size);
                    }, mc);
                }
                skinStep = 1;
            } else if (skinStep == 1 && ItemSkins.revision(GEAR) == 2) {
                ticks = 0;
                skinStep = 2;
            }
            return;
        }
        if (screenshot != null) {
            if (!screenshot.isDone()) return;
            screenshot.join();
            if (session && skinStep == 2) {
                ProbeSkins.verifyPeer(2);
                if (ItemSkins.revision(GEAR) != 2 || iconDraws != 1)
                    throw new IllegalStateException("Session icon draws=" + iconDraws + " revision=" + ItemSkins.revision(GEAR));
                if (iconHitFrames != samples) throw new IllegalStateException("No GUI icon identity on some frames " + iconHitFrames);
                LOG.info("TACZ_SESSION_ICON_PASS revision=2 redraws={} steadyFrames={} reloaded={}", iconDraws, iconHitFrames, reloaded);
                iconHitFrames = 0;
                iconDraws = 0;
                if (reloaded) {
                    if (!reconnected && timer == null) {
                        // Disconnect with a live override and reuse revision 2 in another connection.
                        mc.disconnectWithSavingScreen();
                        ProbeSkins.verifyPeer(0);
                        if (ItemSkins.revision(GEAR) != 0) throw new IllegalStateException("Session survived logout");
                        reconnected = true;
                        started = reloaded = false;
                        world = "tacz-probe-" + UUID.randomUUID();
                        startedAt = System.nanoTime();
                        installed = screenshot = null;
                        ticks = frames = warmUploads = warmOtherUploads = totalDraws = maxDraws = uploads = skinStep = 0;
                        warmVertices = 0;
                        minDraws = Integer.MAX_VALUE;
                        mc.setScreen(new TitleScreen());
                        return;
                    }
                    if (reconnected) LOG.info("TACZ_SESSION_RECONNECT_PASS");
                    var id = mc.player.getUUID();
                    if (registry) LOG.info("TACZ_REGISTRY_WAIT_OUTAGE");
                    else installed = CompletableFuture.runAsync(() -> ProbeSkins.send(server.getPlayerList().getPlayer(id), true), server);
                    skinStep = 3;
                    return;
                }
            }
            if (registry && skinStep == 3) {
                if (!restored) return;
                LOG.info("TACZ_REGISTRY_EXPIRED vertices={}", originalVertices);
                restored = false;
                skinStep = 5;
                return;
            }
            if (registry && skinStep == 5) {
                if (!registryRecovered) return;
                LOG.info("TACZ_REGISTRY_WAIT_REVOKE vertices={}", expectedVertices);
                skinStep = 6;
                return;
            }
            if (session && (skinStep == 3 || skinStep == 6)) {
                if (ItemSkins.revision(GEAR) != 0 || modelProbe && !restored) return;
                if (restored) LOG.info("TACZ_ORIGINAL_MESH_RESTORED vertices={}", originalVertices);
                ProbeSkins.verifyPeer(0);
                LOG.info("TACZ_SESSION_CLEAR_PASS");
                skinStep = 4;
            }
            if (timer != null) {
                if (!timer.poll()) return;
                timer.report(LOG, mode, reloaded ? 2 : 1, expectedVertices);
                if (reloaded) timer.write(mc.gameDirectory.toPath().resolve(world + "-" + mode + ".csv"));
            }
            LOG.info("TACZ_PROBE_SAMPLE path={} reloaded={} frames={} draws={} drawsMin={} drawsMax={} " +
                    "verticesPerFrame={} warmUploads={} warmVertices={} warmOtherUploads={} steadyUploads={} image={}",
                    mode, reloaded, frames, totalDraws, minDraws, maxDraws, expectedVertices, warmUploads,
                    warmVertices, warmOtherUploads, uploads, imageName());
            if (reloaded) {
                finished = true;
                restore(mc);
                mc.disconnectWithSavingScreen();
                LOG.info("TACZ_FLYWHEEL_PROBE_PASS path={} framesBefore={} framesAfter={} world={}",
                        mode, samples, samples, world);
                mc.stop();
                return;
            }
            screenshot = null;
            reloaded = true;
            ticks = frames = warmUploads = warmOtherUploads = totalDraws = maxDraws = uploads = 0;
            warmVertices = 0;
            minDraws = Integer.MAX_VALUE;
            reload = mc.reloadResourcePacks();
            return;
        }
        mc.player.setXRot(0);
        mc.player.setYRot(0);
        if (++ticks == SETTLE_TICKS) mc.getToastManager().clear();
    }

    private void begin(RenderFrameEvent.Pre event) {
        if (finished || installed == null || reload != null || screenshot != null || ticks < SETTLE_TICKS) return;
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null || mc.getOverlay() != null
                || mc.options.getCameraType() != CameraType.FIRST_PERSON || mc.options.hideGui
                || mc.player.getMainArm() != HumanoidArm.RIGHT || !mc.player.getOffhandItem().isEmpty())
            throw new IllegalStateException("Interrupted TaCZ probe view");
        var stack = mc.player.getMainHandItem();
        if (!(stack.getItem() instanceof IGun item) || !GEAR.equals(item.getGunId(stack)))
            throw new IllegalStateException("Expected right-hand fixture " + GEAR);
        if (timer != null && !timer.ready(mc)) return;
        identities = 0;
        draws = otherDraws = vertices = 0;
        measuring = true;
        if (timer != null) timer.begin();
    }

    private void end(RenderFrameEvent.Post event) {
        if (wardrobe != null) wardrobe.frame(Minecraft.getInstance());
        if (!measuring) return;
        if (timer != null) timer.end(draws);
        measuring = false;
        int error = GlStateManager._getError();
        if (error != 0) throw new IllegalStateException("TaCZ probe GL error 0x" + Integer.toHexString(error));
        if (draws != (expectFlywheel ? 1 : 3) || vertices != expectedVertices || otherDraws != 0 || uploads != 0)
            throw new IllegalStateException("Invalid TaCZ hand frame " + frames + " path=" + mode
                    + " draws=" + draws + " otherDraws=" + otherDraws + " expectedVertices=" + expectedVertices
                    + " actualVertices=" + vertices + " uploads=" + uploads);
        if (warmOtherUploads != 0 || warmUploads != (modelProbe ? 2 : mode.equals("tml") ? 3 : 1)
                || warmVertices != (modelProbe ? originalVertices + expectedVertices : expectedVertices))
            throw new IllegalStateException("Unexpected cold mesh uploads, path=" + mode
                    + " count=" + warmUploads + " other=" + warmOtherUploads + " vertices=" + warmVertices);
        if (identities == 1 && iconDraws == 1) iconHitFrames++;
        totalDraws += draws;
        minDraws = Math.min(minDraws, draws);
        maxDraws = Math.max(maxDraws, draws);
        if (++frames != samples) return;
        var mc = Minecraft.getInstance();
        var target = mc.gameDirectory.toPath().resolve(imageName());
        var write = new CompletableFuture<Void>();
        screenshot = write;
        Screenshot.takeScreenshot(mc.getMainRenderTarget(), image -> {
            try (image) {
                image.writeToFile(target);
                if (session) ProbeSkins.check(image, modelProbe);
            } catch (IOException | RuntimeException errorWriting) {
                write.completeExceptionally(errorWriting);
                return;
            }
            write.complete(null);
        });
    }

    private String imageName() {
        return world + "-" + mode + (reloaded ? "-after.png" : "-before.png");
    }

    private void restore(Minecraft mc) {
        measuring = false;
        PolyMeshGpuRenderer.observer = null;
        activeSession = null;
        if (timer != null) timer.close();
        if (initialCamera != null) {
            mc.options.setCameraType(initialCamera);
            mc.options.hideGui = initialHidden;
            initialCamera = null;
        }
    }
}
