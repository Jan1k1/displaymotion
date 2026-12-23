package org.jan1k.displaymotion.mcp;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import org.jan1k.displaymotion.Animation;
import org.jan1k.displaymotion.Pose;

import java.awt.image.BufferedImage;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DesignTest {

    private static Design parse(String json) {
        return Design.parse(JsonParser.parseString(json).getAsJsonObject());
    }

    @Test
    void sameColoredPixelsBecomeOneRectangle() {
        Design design = parse("""
                {"parts": [{"type": "pixels", "name": "p", "pos": [0, 1, 0], "rows": ["rr", "rr"], "palette": {"r": "#ff0000"}}]}""");

        assertEquals(6, design.leaves().size());
        assertEquals(0.125f, design.leaves().getFirst().size()[0], 1e-6f);
    }

    @Test
    void aFlatPictureIsOnlyFronts() {
        Design design = parse("""
                {"parts": [{"type": "pixels", "pos": [0, 1, 0], "depth": 0, "rows": ["rg"], "palette": {"r": "#ff0000", "g": "#00ff00"}}]}""");

        assertEquals(2, design.leaves().size());
    }

    @Test
    void aBigBuildSplitsAndEveryPieceGetsItsGroup() {
        StringBuilder parts = new StringBuilder();
        for (int i = 0; i < 80; i++) {
            parts.append(i == 0 ? "" : ",").append("{\"type\":\"box\",\"group\":\"arm\",\"color\":\"#336699\",\"pos\":[0,1,0],\"size\":[1,1,1]}");
        }
        Design design = parse("{\"groups\":[{\"name\":\"arm\",\"pos\":[0,1,0]}],\"parts\":[" + parts + "]}");

        var bins = design.bins(256);

        assertEquals(3, bins.size());
        for (Design.Bin bin : bins) {
            assertEquals("arm", bin.groups().getFirst().name());
            assertTrue(bin.groups().size() + bin.leaves().stream().mapToInt(Design.Leaf::parts).sum() <= 256);
        }
    }

    @Test
    void mistakesSayWhatIsWrong() {
        assertThrows(IllegalArgumentException.class, () -> parse("{\"parts\":[]}"));
        assertThrows(IllegalArgumentException.class, () -> parse("""
                {"parts": [{"type": "box", "color": "red", "pos": [0, 0, 0], "size": [1, 1, 1]}]}"""));
        assertThrows(IllegalArgumentException.class, () -> parse("""
                {"parts": [{"type": "box", "color": "#ff0000", "pos": [0, 0, 0], "size": [1, 1, 1], "group": "nope"}]}"""));
    }

    @Test
    void thePreviewPosesAGroupAndItsParts() {
        Design design = parse("""
                {"groups": [{"name": "arm", "pos": [0, 1, 0]}],
                 "parts": [{"type": "face", "group": "arm", "color": "#ff0000", "pos": [1, 1, 0], "size": [1, 1]}]}""");
        Animation turn = Animation.keyframes().at(0, Pose.IDENTITY).at(10, Pose.IDENTITY.withRotation(0f, 0f, 90f)).build();

        float[] corner = Preview.quads(design, Collections.singletonMap("arm", turn), 10).getFirst().corners()[0];

        assertEquals(0.5f, corner[0], 1e-4f);
        assertEquals(1.5f, corner[1], 1e-4f);
    }

    private static final float[][] WALL = {{1, 0, 5}, {-1, 0, 5}, {-1, 2, 5}, {1, 2, 5}};

    private static BufferedImage photo(Photo.Surface... surfaces) {
        return Photo.render(new Photo.Shot(List.of(surfaces), new float[]{0, 1, 0},
                new float[]{0, 1, 5}, 70f, 0x000000, 0x000000), 160, 90);
    }

    @Test
    void aPhotoSeesAWallAheadAndCutsTheFloorUnderTheCamera() {
        var floor = new float[][]{{-9, 0, 9}, {9, 0, 9}, {9, 0, -9}, {-9, 0, -9}};

        BufferedImage image = photo(new Photo.Surface(WALL, null, null, 0xff0000, 0f),
                new Photo.Surface(floor, null, null, 0x00ff00, 0f));

        assertEquals(0xff0000, image.getRGB(80, 45) & 0xffffff);
        assertEquals(0x00ff00, image.getRGB(80, 85) & 0xffffff);
        assertEquals(0x000000, image.getRGB(80, 2) & 0xffffff);
        assertEquals(2f, parse("""
                {"parts": [{"type": "box", "color": "#ff0000", "pos": [0, 1, 0], "size": [1, 2, 1]}]}""").bounds()[1], 1e-6f);
    }

    @Test
    void aTextureIsTheRightWayUpAndItsHolesShowTheSky() {
        var tile = new Textures.Tile(2, 2, new int[]{0xffff0000, 0xff00ff00, 0xff0000ff, 0x00ffffff});
        var uv = new float[][]{{0, 1}, {1, 1}, {1, 0}, {0, 0}};

        BufferedImage image = photo(new Photo.Surface(WALL, tile, uv, 0xffffff, 0f));

        assertEquals(0xff0000, image.getRGB(74, 39) & 0xffffff);
        assertEquals(0x00ff00, image.getRGB(86, 39) & 0xffffff);
        assertEquals(0x0000ff, image.getRGB(74, 51) & 0xffffff);
        assertEquals(0x000000, image.getRGB(86, 51) & 0xffffff);
    }

    @Test
    void thePictureShowsTheFrontWithXOnTheRight() {
        Design design = parse("""
                {"parts": [{"type": "face", "color": "#ff0000", "pos": [-1, 1, 0], "size": [1, 1]},
                           {"type": "face", "color": "#0000ff", "pos": [1, 1, 0], "size": [1, 1]}]}""");

        BufferedImage image = Preview.render(design, "front");
        int middle = Preview.SIZE / 2;

        assertEquals(0xff0000, image.getRGB(Preview.SIZE / 8, middle) & 0xffffff);
        assertEquals(0x0000ff, image.getRGB(Preview.SIZE * 7 / 8, middle) & 0xffffff);
    }

    @Test
    void aBoxHasNoHolesFromAnyView() {
        Design design = parse("""
                {"parts": [{"type": "box", "color": "#ffffff", "pos": [0, 1, 0], "size": [1, 1, 1]}]}""");

        for (String view : new String[]{"angle", "front", "back", "side", "top"}) {
            BufferedImage image = Preview.render(design, view);
            int middle = image.getRGB(Preview.SIZE / 2, Preview.SIZE / 2) & 0xffffff;
            assertTrue(middle != Preview.BACKGROUND && middle != Preview.CHECKER, view);
        }
    }
}
