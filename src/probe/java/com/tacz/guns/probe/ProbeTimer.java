package com.tacz.guns.probe;

import com.mojang.blaze3d.systems.TimerQuery;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Render thread only. Retire queries in submission order, outside the CPU measurement. */
final class ProbeTimer implements AutoCloseable {
    static final int WARMUP = 120;
    static final int SAMPLES = 360;
    private final long[] cpuNs = new long[SAMPLES];
    private final long[] gpuNs = new long[SAMPLES];
    private final int[] drawCalls = new int[SAMPLES];
    private final List<String> rows = new ArrayList<>(2 * SAMPLES + 1);
    private final ArrayDeque<TimerQuery.FrameProfile> pending = new ArrayDeque<>();
    private final TimerQuery query = TimerQuery.getInstance();
    private int width;
    private int height;
    private long started;
    private boolean recording;
    private int submitted;
    private int retired;
    private int warmup;

    ProbeTimer() {
        rows.add("path,round,width,height,vertices,frame,draws,cpu_ns,gpu_ns");
    }

    boolean ready(Minecraft mc) {
        if (mc.options.enableVsync().get() || mc.getFramerateLimitTracker().getFramerateLimit() < 260)
            throw new IllegalStateException("TaCZ timing requires VSync off and an unlimited frame rate");
        if (!mc.isWindowActive()) {
            if (submitted > 0) throw new IllegalStateException("TaCZ timing lost window focus");
            warmup = 0;
            return false;
        }
        if (width == 0) {
            width = mc.getWindow().getWidth();
            height = mc.getWindow().getHeight();
        } else if (width != mc.getWindow().getWidth() || height != mc.getWindow().getHeight()) {
            throw new IllegalStateException("TaCZ timing requires a stable framebuffer size");
        }
        if (warmup < WARMUP) {
            warmup++;
            return false;
        }
        poll();
        return true;
    }

    void begin() {
        if (recording || query.isRecording()) throw new IllegalStateException("GPU profiler is already active");
        query.beginProfile();
        recording = true;
        started = System.nanoTime();
    }

    void end(int draws) {
        long elapsed = System.nanoTime() - started;
        pending.addLast(query.endProfile());
        recording = false;
        if (elapsed <= 0) throw new IllegalStateException("Invalid CPU sample");
        drawCalls[submitted] = draws;
        cpuNs[submitted++] = elapsed;
    }

    boolean poll() {
        while (!pending.isEmpty() && pending.getFirst().isDone()) {
            long elapsed = pending.removeFirst().get();
            if (elapsed <= 0) throw new IllegalStateException("Invalid GPU sample");
            gpuNs[retired++] = elapsed;
        }
        return pending.isEmpty();
    }

    void report(Logger log, String mode, int round, int vertices) {
        if (recording || submitted != SAMPLES || retired != SAMPLES)
            throw new IllegalStateException("Incomplete TaCZ timing samples");
        for (int i = 0; i < SAMPLES; i++) {
            rows.add(mode + "," + round + "," + width + "," + height + "," + vertices + "," + i + ","
                    + drawCalls[i] + "," + cpuNs[i] + "," + gpuNs[i]);
        }
        Arrays.sort(cpuNs);
        Arrays.sort(gpuNs);
        int median = SAMPLES / 2 - 1;
        int p95 = (SAMPLES * 95 + 99) / 100 - 1;
        log.info("TACZ_PROBE_TIMING path={} round={} size={}x{} warmup={} samples={} vertices={} " +
                        "cpuP50Ns={} cpuP95Ns={} gpuP50Ns={} gpuP95Ns={}",
                mode, round, width, height, WARMUP, SAMPLES, vertices, cpuNs[median], cpuNs[p95],
                gpuNs[median], gpuNs[p95]);
        warmup = submitted = retired = 0;
    }

    void write(Path path) {
        try {
            Files.write(path, rows);
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    @Override
    public void close() {
        if (recording) {
            query.endProfile().cancel();
            recording = false;
        }
        while (!pending.isEmpty()) pending.removeFirst().cancel();
    }
}
