package org.jan1k.displaymotion.mcp;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class TexturesTest {

    @TempDir
    Path folder;

    @Test
    void aTurnedFurnaceHasItsFrontOnThatSide() throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(folder.resolve("client.jar")))) {
            json(zip, "blockstates/furnace", """
                    {"variants": {"facing=north": {"model": "block/furnace"},
                                  "facing=east": {"model": "block/furnace", "y": 90}}}""");
            json(zip, "models/block/orientable", """
                    {"textures": {"front": "#front", "up": "#top"}}""");
            json(zip, "models/block/furnace", """
                    {"parent": "block/orientable",
                     "textures": {"front": "block/front", "side": "block/side", "top": "block/top"}}""");
            png(zip, "block/front", 0xffff0000);
            png(zip, "block/side", 0xff00ff00);
            png(zip, "block/top", 0xff0000ff);
        }

        try (Textures textures = Textures.open(folder)) {
            Textures.Look look = textures.look("minecraft:furnace[facing=east,lit=false]");

            assertEquals(0x0000ff, look.faces()[0].argb()[0] & 0xffffff);
            assertEquals(0xff0000, look.faces()[3].argb()[0] & 0xffffff);
            assertEquals(0x00ff00, look.faces()[2].argb()[0] & 0xffffff);
            assertNull(textures.look("minecraft:nope"));
        }
    }

    private static void json(ZipOutputStream zip, String name, String json) throws IOException {
        zip.putNextEntry(new ZipEntry("assets/minecraft/" + name + ".json"));
        zip.write(json.getBytes(StandardCharsets.UTF_8));
    }

    private static void png(ZipOutputStream zip, String name, int argb) throws IOException {
        BufferedImage image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, argb);
        zip.putNextEntry(new ZipEntry("assets/minecraft/textures/" + name + ".png"));
        ImageIO.write(image, "png", (OutputStream) zip);
    }
}
