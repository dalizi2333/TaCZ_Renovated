package com.tacz.guns.client.renderer.item;

import com.mojang.logging.LogUtils;
import dev.engine_room.flywheel.api.skin.SkinAsset;
import dev.engine_room.flywheel.api.skin.SkinPixels;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.neoforged.fml.loading.FMLPaths;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;

/** Local sources only. Discover filenames on reload. Open one user-chosen model on demand. */
final class GunFinishLibrary {
    private static final String PREFIX = "tacz_aic/skins/";
    private static final Pattern FILE = Pattern.compile("([a-z0-9_.-]+)/([a-z0-9_./-]+)/([^/\\p{Cntrl}§]{1,80})\\.(fwskin|png)");
    private static final int PNG_LIMIT = 1 << 20;

    interface Input { InputStream open() throws IOException; }

    record Finish(SkinPixels base, SkinPixels icon, SkinAsset model) {}

    record Source(String id, String gun, String name, Input input) {
        Finish load() throws IOException {
            boolean png = id.endsWith(".png");
            int limit = png ? PNG_LIMIT : SkinAsset.MAX_BYTES;
            byte[] bytes;
            try (var in = input.open()) {
                bytes = in.readNBytes(limit + 1);
                if (bytes.length > limit) throw new IOException("Finish exceeds size limit");
            }
            if (png) return new Finish(png(bytes), null, null);
            var skin = SkinAsset.decode(bytes);
            if (skin.isAvatar()) throw new IOException("Expected a gun finish");
            return new Finish(skin.palette(), skin.icon(), skin);
        }
    }

    private static SkinPixels png(byte[] bytes) throws IOException {
        // Never let ImageIO choose a disk cache. Bound the dimensions before allocating the image.
        try (var in = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var reader = ImageIO.getImageReadersByFormatName("png").next();
            try {
                reader.setInput(in, true, true);
                int w = reader.getWidth(0), h = reader.getHeight(0);
                SkinPixels.pixelCount(w, h);
                var image = reader.read(0);
                return new SkinPixels(w, h, image.getRGB(0, 0, w, h, null, 0, w));
            } finally {
                reader.dispose();
            }
        }
    }

    record Index(Map<String, Source> sources, Map<UUID, String> choices) {
        List<Source> forGun(Identifier gun) {
            var id = gun.toString();
            return sources.values().stream().filter(source -> source.gun().equals(id))
                    .sorted(java.util.Comparator.comparing(Source::id, String.CASE_INSENSITIVE_ORDER)
                            .thenComparing(Source::id)).toList();
        }
    }

    static Path root() { return FMLPaths.CONFIGDIR.get().resolve("tacz_aic"); }

    static Index scan(ResourceManager manager) {
        var sources = new HashMap<String, Source>();
        // An enabled downloaded server pack must never supply a remembered client selection.
        manager.listResourceStacks("tacz_aic/skins", id -> id.getPath().startsWith(PREFIX)).forEach((id, stack) -> {
            String path = id.getNamespace() + "/" + id.getPath().substring(PREFIX.length());
            for (var resource : stack) {
                if (resource.source().location().source() != PackSource.SERVER) add(sources, path, resource::open);
            }
        });
        return local(root(), sources);
    }

    static Index local(Path root, Map<String, Source> sources) {
        Path skins = root.resolve("skins");
        if (Files.isDirectory(skins, LinkOption.NOFOLLOW_LINKS)) {
            try (var files = Files.walk(skins)) {
                Path base = skins.toRealPath();
                for (var it = files.iterator(); it.hasNext();) {
                    var file = it.next();
                    if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) continue;
                    add(sources, skins.relativize(file).toString().replace('\\', '/'), () -> {
                        Path path = file.toRealPath();
                        if (!path.startsWith(base)) throw new IOException("Finish outside skin directory");
                        return Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS);
                    });
                }
            } catch (IOException | RuntimeException error) {
                LogUtils.getLogger().warn("Could not list local gun finishes", error);
            }
        }
        Map<UUID, String> choices = new HashMap<>();
        var preferences = root.resolve("finishes.txt");
        if (Files.isRegularFile(preferences, LinkOption.NOFOLLOW_LINKS)) {
            try (var in = Files.newBufferedReader(preferences)) {
                for (String line; (line = in.readLine()) != null;) {
                    if (line.length() <= 37 || line.charAt(36) != '\t') continue;
                    String key = line.substring(37);
                    if (!FILE.matcher(key).matches()) continue;
                    try {
                        choices.put(UUID.fromString(line.substring(0, 36)), key);
                    } catch (IllegalArgumentException ignored) {}
                }
            } catch (IOException error) {
                LogUtils.getLogger().warn("Could not read local gun finish preferences", error);
            }
        }
        return new Index(Map.copyOf(sources), Map.copyOf(choices));
    }

    private static void add(Map<String, Source> sources, String id, Input input) {
        var match = FILE.matcher(id);
        if (!match.matches() || id.contains("/../") || id.contains("/./") || id.contains("//")) return;
        var source = new Source(id, match.group(1) + ":" + match.group(2), match.group(3), input);
        sources.put(id, source);
    }

    /** Only public instance IDs and manually selected local paths are persisted. */
    static void save(Path root, Map<UUID, String> choices) throws IOException {
        Files.createDirectories(root);
        var path = root.resolve("finishes.txt");
        var tmp = Files.createTempFile(root, "finishes-", ".tmp");
        try {
            try (var out = Files.newBufferedWriter(tmp)) {
                for (var entry : new TreeMap<>(choices).entrySet()) {
                    if (!FILE.matcher(entry.getValue()).matches()) throw new IOException("Invalid local finish path");
                    out.write(entry.getKey() + "\t" + entry.getValue() + "\n");
                }
            }
            try {
                Files.move(tmp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private GunFinishLibrary() {}
}
