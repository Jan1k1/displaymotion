package org.jan1k.displaymotion.mcp;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

// a picture with perspective, like a player sees it. everything is already in world space
final class Photo {

    private static final float NEAR = 0.05f;
    // drawn this much bigger and then shrunk, so the edges are smooth
    private static final int SMOOTH = 2;

    // corners like in Preview.Quad. no tile means the color is all of it, else the color shades the tile
    record Surface(float[][] corners, Textures.Tile tile, float[][] uv, int color, float fog) {
    }

    record Shot(List<Surface> surfaces, float[] eye, float[] target, float fov, int sky, int horizon) {
    }

    private Photo() {
    }

    static BufferedImage render(Shot shot, int width, int height) {
        int w = width * SMOOTH;
        int h = height * SMOOTH;
        int[] pixels = new int[w * h];
        float[] depth = new float[w * h];
        for (int y = 0; y < h; y++) {
            int color = mix(shot.sky(), shot.horizon(), (float) y / h);
            for (int x = 0; x < w; x++) {
                pixels[y * w + x] = color;
            }
        }
        float[] forward = unit(minus(shot.target(), shot.eye()));
        float[] right = unit(cross(forward, new float[]{0f, 1f, 0f}));
        float[] up = cross(right, forward);
        float focal = (float) (h / 2.0 / Math.tan(Math.toRadians(shot.fov()) / 2.0));
        for (Surface surface : shot.surfaces()) {
            float[][] c = surface.corners();
            float[] normal = cross(minus(c[1], c[0]), minus(c[3], c[0]));
            if (dot(normal, minus(shot.eye(), c[0])) <= 0f) {
                continue;
            }
            List<float[]> seen = new ArrayList<>(4);
            for (int i = 0; i < 4; i++) {
                float[] d = minus(c[i], shot.eye());
                float u = surface.tile() == null ? 0f : surface.uv()[i][0];
                float v = surface.tile() == null ? 0f : surface.uv()[i][1];
                seen.add(new float[]{dot(d, right), dot(d, up), dot(d, forward), u, v});
            }
            List<float[]> front = clip(seen);
            if (front.size() < 3) {
                continue;
            }
            float[][] screen = new float[front.size()][];
            for (int i = 0; i < screen.length; i++) {
                float[] p = front.get(i);
                // over the distance, these stay straight across the screen
                screen[i] = new float[]{w / 2f + p[0] / p[2] * focal, h / 2f - p[1] / p[2] * focal,
                        1f / p[2], p[3] / p[2], p[4] / p[2]};
            }
            for (int i = 1; i + 1 < screen.length; i++) {
                fill(pixels, depth, w, h, screen[0], screen[i], screen[i + 1], surface, shot.horizon());
            }
        }
        return shrink(pixels, width, height);
    }

    private static void fill(int[] pixels, float[] depth, int width, int height, float[] a, float[] b, float[] c,
                             Surface surface, int horizon) {
        float area = (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]);
        if (Math.abs(area) < 1e-6f) {
            return;
        }
        int fromX = Math.max(0, (int) Math.floor(Math.min(a[0], Math.min(b[0], c[0]))));
        int toX = Math.min(width - 1, (int) Math.ceil(Math.max(a[0], Math.max(b[0], c[0]))));
        int fromY = Math.max(0, (int) Math.floor(Math.min(a[1], Math.min(b[1], c[1]))));
        int toY = Math.min(height - 1, (int) Math.ceil(Math.max(a[1], Math.max(b[1], c[1]))));
        Textures.Tile tile = surface.tile();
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
                float near = u * a[2] + v * b[2] + w * c[2];
                if (near <= depth[y * width + x]) {
                    continue;
                }
                int color = surface.color();
                if (tile != null) {
                    int tx = Math.clamp((int) ((u * a[3] + v * b[3] + w * c[3]) / near * tile.width()), 0, tile.width() - 1);
                    int ty = Math.clamp((int) ((u * a[4] + v * b[4] + w * c[4]) / near * tile.height()), 0, tile.height() - 1);
                    int texel = tile.argb()[ty * tile.width() + tx];
                    // see through parts of glass, leaves and plants
                    if (texel >>> 24 < 128) {
                        continue;
                    }
                    color = times(texel, color);
                }
                depth[y * width + x] = near;
                pixels[y * width + x] = surface.fog() > 0f ? mix(color, horizon, surface.fog()) : color;
            }
        }
    }

    // cuts off what is behind the camera
    private static List<float[]> clip(List<float[]> polygon) {
        List<float[]> out = new ArrayList<>(5);
        for (int i = 0; i < polygon.size(); i++) {
            float[] a = polygon.get(i);
            float[] b = polygon.get((i + 1) % polygon.size());
            if (a[2] >= NEAR) {
                out.add(a);
            }
            if (a[2] >= NEAR != b[2] >= NEAR) {
                float t = (NEAR - a[2]) / (b[2] - a[2]);
                float[] cut = new float[a.length];
                for (int k = 0; k < a.length; k++) {
                    cut[k] = a[k] + (b[k] - a[k]) * t;
                }
                out.add(cut);
            }
        }
        return out;
    }

    private static BufferedImage shrink(int[] big, int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int red = 0;
                int green = 0;
                int blue = 0;
                for (int dy = 0; dy < SMOOTH; dy++) {
                    for (int dx = 0; dx < SMOOTH; dx++) {
                        int rgb = big[(y * SMOOTH + dy) * width * SMOOTH + x * SMOOTH + dx];
                        red += rgb >> 16 & 255;
                        green += rgb >> 8 & 255;
                        blue += rgb & 255;
                    }
                }
                int count = SMOOTH * SMOOTH;
                image.setRGB(x, y, red / count << 16 | green / count << 8 | blue / count);
            }
        }
        return image;
    }

    static int times(int argb, int color) {
        int red = (argb >> 16 & 255) * (color >> 16 & 255) / 255;
        int green = (argb >> 8 & 255) * (color >> 8 & 255) / 255;
        int blue = (argb & 255) * (color & 255) / 255;
        return red << 16 | green << 8 | blue;
    }

    private static int mix(int from, int to, float amount) {
        int red = Math.round((from >> 16 & 255) + ((to >> 16 & 255) - (from >> 16 & 255)) * amount);
        int green = Math.round((from >> 8 & 255) + ((to >> 8 & 255) - (from >> 8 & 255)) * amount);
        int blue = Math.round((from & 255) + ((to & 255) - (from & 255)) * amount);
        return red << 16 | green << 8 | blue;
    }

    private static float[] minus(float[] a, float[] b) {
        return new float[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]};
    }

    private static float dot(float[] a, float[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    private static float[] cross(float[] a, float[] b) {
        return new float[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    private static float[] unit(float[] a) {
        float length = (float) Math.sqrt(dot(a, a));
        return length == 0f ? new float[]{0f, 0f, 1f} : new float[]{a[0] / length, a[1] / length, a[2] / length};
    }
}
