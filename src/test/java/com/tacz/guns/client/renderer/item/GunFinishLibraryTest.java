package com.tacz.guns.client.renderer.item;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class GunFinishLibraryTest {
    @TempDir Path root;

    @Test void onlyIndexLocalFilesAndDecodeWhenChosen() throws IOException {
        var dir = Files.createDirectories(root.resolve("skins/example/weapons/test"));
        var image = new BufferedImage(2, 3, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 1, 0xffccbbaa);
        ImageIO.write(image, "PNG", dir.resolve("Red.png").toFile());
        Files.writeString(dir.resolve("Broken.fwskin"), "not an asset");
        Files.writeString(dir.resolve("No.fwavatar"), "ignored");
        Files.writeString(dir.resolve("Bad§Name.png"), "ignored");
        var index = GunFinishLibrary.local(root, new HashMap<>());
        assertEquals(2, index.sources().size());
        var red = index.sources().get("example/weapons/test/Red.png");
        assertEquals("example:weapons/test", red.gun());
        assertEquals("Red", red.name());
        var data = red.load();
        assertNull(data.model());
        assertNull(data.icon());
        assertEquals(0xffccbbaa, data.base().argb(0, 1));
        assertThrows(IllegalArgumentException.class, index.sources().get("example/weapons/test/Broken.fwskin")::load);
        assertFalse(Files.exists(root.resolve("finishes.txt")));
        ImageIO.write(new BufferedImage(257, 1, BufferedImage.TYPE_INT_RGB), "PNG", dir.resolve("Red.png").toFile());
        assertThrows(IllegalArgumentException.class, red::load);
    }

    @Test void keepTwoIdenticalGunsDistinctAndRejectServerKeys() throws IOException {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        var saved = Map.of(a, "demo/gun/Red.png", b, "demo/gun/Blue.fwskin");
        GunFinishLibrary.save(root, saved);
        assertEquals(saved, GunFinishLibrary.local(root, new HashMap<>()).choices());
        assertThrows(IOException.class, () -> GunFinishLibrary.save(root, Map.of(a, "flywheel:choice/demo/gun/red")));
        assertThrows(IOException.class, () -> GunFinishLibrary.save(root, Map.of(a, "demo/gun/Red.png\ntext")));
        assertEquals(saved, GunFinishLibrary.local(root, new HashMap<>()).choices());
        GunFinishLibrary.save(root, Map.of(b, saved.get(b)));
        assertEquals(Map.of(b, saved.get(b)), GunFinishLibrary.local(root, new HashMap<>()).choices());
    }
}
