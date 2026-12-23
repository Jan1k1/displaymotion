package org.jan1k.displaymotion.mcp;

import org.jan1k.displaymotion.Affine;
import org.jan1k.displaymotion.Animation;
import org.jan1k.displaymotion.Pose;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

// a tiny renderer so the agent can see what it built, the server has no camera
final class Preview {

    static final int SIZE = 640;
    // checkered, so a part with the same color as the background still shows
    static final int BACKGROUND = 0x8a94a6;
    static final int CHECKER = 0x9aa4b6;
    private static final int GROUND = 0x5d6675;

    // corners are bottom left, bottom right, top right, top left, seen from the front of the face
    record Quad(float[][] corners, int argb) {
    }

    private Preview() {
    }

    static byte[] png(Design design, String view, Map<String, Animation> moves, float tick) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(render(design, view, moves, tick), "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static BufferedImage render(Design design, String view) {
        return render(design, view, Collections.emptyMap(), 0f);
    }

    static BufferedImage render(Design design, String view, Map<String, Animation> moves, float tick) {
        float yaw = switch (view) {
            case "front", "top" -> 0f;
            case "back" -> 180f;
            case "side" -> -90f;
            default -> -35f;
        };
        float pitch = switch (view) {
            case "top" -> 90f;
            case "front", "back", "side" -> 0f;
            default -> 25f;
        };
        float[] turn = new float[Affine.SIZE];
        float[] tilt = new float[Affine.SIZE];
        float[] camera = new float[Affine.SIZE];
        Affine.fromPose(0f, 0f, 0f, 0f, yaw, 0f, 1f, 1f, 1f, turn, 0);
        Affine.fromPose(0f, 0f, 0f, pitch, 0f, 0f, 1f, 1f, 1f, tilt, 0);
        Affine.multiply(tilt, 0, turn, 0, camera, 0);

        List<Quad> quads = quads(design, moves, tick);
        float minX = Float.MAX_VALUE;
        float minY = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE;
        float maxY = -Float.MAX_VALUE;
        for (Quad quad : quads) {
            for (int i = 0; i < 4; i++) {
                quad.corners()[i] = point(camera, quad.corners()[i][0], quad.corners()[i][1], quad.corners()[i][2]);
                minX = Math.min(minX, quad.corners()[i][0]);
                maxX = Math.max(maxX, quad.corners()[i][0]);
                minY = Math.min(minY, quad.corners()[i][1]);
                maxY = Math.max(maxY, quad.corners()[i][1]);
            }
        }
        float scale = SIZE * 0.9f / Math.max(0.1f, Math.max(maxX - minX, maxY - minY));
        float midX = (minX + maxX) / 2f;
        float midY = (minY + maxY) / 2f;

        BufferedImage image = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_RGB);
        float[] depth = new float[SIZE * SIZE];
        java.util.Arrays.fill(depth, -Float.MAX_VALUE);
        int ground = Math.round(SIZE / 2f + midY * scale);
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                image.setRGB(x, y, pitch == 0f && y >= ground ? GROUND : (x / 16 + y / 16) % 2 == 0 ? BACKGROUND : CHECKER);
            }
        }
        for (Quad quad : quads) {
            float[][] c = quad.corners();
            float[][] screen = new float[4][];
            for (int i = 0; i < 4; i++) {
                screen[i] = new float[]{SIZE / 2f + (c[i][0] - midX) * scale, SIZE / 2f - (c[i][1] - midY) * scale, c[i][2]};
            }
            // the game only draws the front of a face, so the picture does too. that way holes show up
            float area = (c[1][0] - c[0][0]) * (c[3][1] - c[0][1]) - (c[1][1] - c[0][1]) * (c[3][0] - c[0][0]);
            if (area <= 1e-7f) {
                continue;
            }
            fill(image, depth, screen[0], screen[1], screen[2], quad.argb());
            fill(image, depth, screen[0], screen[2], screen[3], quad.argb());
        }
        return image;
    }

    static List<Quad> quads(Design design, Map<String, Animation> moves, float tick) {
        List<Quad> quads = new ArrayList<>();
        for (Design.Leaf leaf : design.leaves()) {
            float[] world = placed(design.local(leaf.pos(), leaf.rot(), leaf.group()), moves.get(leaf.name()), tick);
            String name = leaf.group();
            while (name != null) {
                Design.Group group = design.groups().get(name);
                world = times(placed(design.local(group.pos(), group.rot(), group.parent()), moves.get(name), tick), world);
                name = group.parent();
            }
            Animation whole = moves.get(null);
            if (whole != null) {
                world = times(matrix(whole.poseAt(tick)), world);
            }
            float w = leaf.size()[0] / 2f;
            float h = leaf.size()[1] / 2f;
            float d = leaf.size()[2] / 2f;
            if (!leaf.box()) {
                quads.add(quad(world, leaf.argb(), -w, -h, 0f, w, -h, 0f, w, h, 0f, -w, h, 0f));
                continue;
            }
            quads.add(quad(world, Design.shaded(leaf.argb(), 0), -w, -h, d, w, -h, d, w, h, d, -w, h, d));
            quads.add(quad(world, Design.shaded(leaf.argb(), 1), w, -h, -d, -w, -h, -d, -w, h, -d, w, h, -d));
            quads.add(quad(world, Design.shaded(leaf.argb(), 2), w, -h, d, w, -h, -d, w, h, -d, w, h, d));
            quads.add(quad(world, Design.shaded(leaf.argb(), 3), -w, -h, -d, -w, -h, d, -w, h, d, -w, h, -d));
            quads.add(quad(world, Design.shaded(leaf.argb(), 4), -w, h, d, w, h, d, w, h, -d, -w, h, -d));
            quads.add(quad(world, Design.shaded(leaf.argb(), 5), -w, -h, -d, w, -h, -d, w, -h, d, -w, -h, d));
        }
        return quads;
    }

    // the same order as the library: where it rests, then what the animation adds there
    private static float[] placed(Pose rest, Animation move, float tick) {
        float[] matrix = matrix(rest);
        return move == null ? matrix : times(matrix, matrix(move.poseAt(tick)));
    }

    private static float[] matrix(Pose pose) {
        float[] out = new float[Affine.SIZE];
        Affine.fromPose(pose, out, 0);
        return out;
    }

    private static float[] times(float[] outer, float[] inner) {
        float[] out = new float[Affine.SIZE];
        Affine.multiply(outer, 0, inner, 0, out, 0);
        return out;
    }

    private static Quad quad(float[] m, int argb, float... c) {
        float[][] corners = new float[4][];
        for (int i = 0; i < 4; i++) {
            corners[i] = point(m, c[i * 3], c[i * 3 + 1], c[i * 3 + 2]);
        }
        return new Quad(corners, argb);
    }

    private static float[] point(float[] m, float x, float y, float z) {
        return new float[]{
                m[0] * x + m[3] * y + m[6] * z + m[9],
                m[1] * x + m[4] * y + m[7] * z + m[10],
                m[2] * x + m[5] * y + m[8] * z + m[11]};
    }

    private static void fill(BufferedImage image, float[] depth, float[] a, float[] b, float[] c, int argb) {
        float area = (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]);
        if (Math.abs(area) < 1e-6f) {
            return;
        }
        int fromX = Math.max(0, (int) Math.floor(Math.min(a[0], Math.min(b[0], c[0]))));
        int toX = Math.min(SIZE - 1, (int) Math.ceil(Math.max(a[0], Math.max(b[0], c[0]))));
        int fromY = Math.max(0, (int) Math.floor(Math.min(a[1], Math.min(b[1], c[1]))));
        int toY = Math.min(SIZE - 1, (int) Math.ceil(Math.max(a[1], Math.max(b[1], c[1]))));
        for (int y = fromY; y <= toY; y++) {
            for (int x = fromX; x <= toX; x++) {
                float px = x + 0.5f;
                float py = y + 0.5f;
                float u = ((b[0] - px) * (c[1] - py) - (b[1] - py) * (c[0] - px)) / area;
                float v = ((c[0] - px) * (a[1] - py) - (c[1] - py) * (a[0] - px)) / area;
                float w = 1f - u - v;
                if (u < -1e-4f || v < -1e-4f || w < -1e-4f) {
                    continue;
                }
                float z = u * a[2] + v * b[2] + w * c[2];
                if (z > depth[y * SIZE + x]) {
                    depth[y * SIZE + x] = z;
                    image.setRGB(x, y, argb);
                }
            }
        }
    }
}
