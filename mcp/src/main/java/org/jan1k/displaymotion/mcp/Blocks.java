package org.jan1k.displaymotion.mcp;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.util.BoundingBox;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

// the blocks around a spot, as something Photo can draw. main thread only
final class Blocks {

    private static final int REACH = 32;
    private static final int BELOW = 4;
    private static final int ABOVE = 14;
    // further than this they fade out, so the edge of what we read does not show
    private static final float FOG_FROM = 22f;
    // up, south, north, east, west, down: the step to the neighbor, the light, then 4 corners bottom left first
    private static final float[][] SIDES = {
            {0, 1, 0, 1f, 0, 1, 1, 1, 1, 1, 1, 1, 0, 0, 1, 0},
            {0, 0, 1, 0.8f, 0, 0, 1, 1, 0, 1, 1, 1, 1, 0, 1, 1},
            {0, 0, -1, 0.8f, 1, 0, 0, 0, 0, 0, 0, 1, 0, 1, 1, 0},
            {1, 0, 0, 0.6f, 1, 0, 1, 1, 0, 0, 1, 1, 0, 1, 1, 1},
            {-1, 0, 0, 0.6f, 0, 0, 0, 0, 0, 1, 0, 1, 1, 0, 1, 0},
            {0, -1, 0, 0.5f, 0, 0, 0, 1, 0, 0, 1, 0, 1, 0, 0, 1}};
    // both diagonals, seen from both sides
    private static final float[][][] CROSS = {
            {{0, 0, 0}, {1, 0, 1}, {1, 1, 1}, {0, 1, 0}},
            {{1, 0, 1}, {0, 0, 0}, {0, 1, 0}, {1, 1, 1}},
            {{0, 0, 1}, {1, 0, 0}, {1, 1, 0}, {0, 1, 1}},
            {{1, 0, 0}, {0, 0, 1}, {0, 1, 1}, {1, 1, 0}}};

    private Blocks() {
    }

    // textures can be null, then every block is its color on a map
    static List<Photo.Surface> around(Location spot, float light, Textures textures) {
        World world = spot.getWorld();
        List<Photo.Surface> surfaces = new ArrayList<>();
        int low = Math.max(world.getMinHeight(), spot.getBlockY() - BELOW);
        int high = Math.min(world.getMaxHeight() - 1, spot.getBlockY() + ABOVE);
        for (int x = spot.getBlockX() - REACH; x <= spot.getBlockX() + REACH; x++) {
            for (int z = spot.getBlockZ() - REACH; z <= spot.getBlockZ() + REACH; z++) {
                float away = (float) Math.hypot(x + 0.5 - spot.getX(), z + 0.5 - spot.getZ());
                float fog = Math.clamp((away - FOG_FROM) / (REACH - FOG_FROM), 0f, 1f);
                // works with nobody online, but never generates new land
                if (fog >= 1f || !world.isChunkLoaded(x >> 4, z >> 4) && !world.loadChunk(x >> 4, z >> 4, false)) {
                    continue;
                }
                for (int y = low; y <= high; y++) {
                    if (!world.getType(x, y, z).isAir() && !buried(world, x, y, z)) {
                        add(surfaces, world.getBlockAt(x, y, z), textures, light, fog);
                    }
                }
            }
        }
        return surfaces;
    }

    private static boolean buried(World world, int x, int y, int z) {
        for (float[] side : SIDES) {
            if (!world.getType(x + (int) side[0], y + (int) side[1], z + (int) side[2]).isOccluding()) {
                return false;
            }
        }
        return true;
    }

    private static void add(List<Photo.Surface> surfaces, Block block, Textures textures, float light, float fog) {
        Material material = block.getType();
        BlockData data = block.getBlockData();
        Textures.Look look = textures == null ? null : textures.look(data.getAsString());
        int x = block.getX();
        int y = block.getY();
        int z = block.getZ();
        if (look != null && look.cross()) {
            for (float[][] quad : CROSS) {
                float[][] corners = new float[4][];
                for (int i = 0; i < 4; i++) {
                    corners[i] = new float[]{x + quad[i][0], y + quad[i][1], z + quad[i][2]};
                }
                float[][] uv = {{0, 1}, {1, 1}, {1, 0}, {0, 0}};
                surfaces.add(new Photo.Surface(corners, look.faces()[0], uv, gray(light), fog));
            }
            return;
        }
        boolean liquid = material == Material.WATER || material == Material.LAVA;
        Collection<BoundingBox> boxes = liquid ? List.of(new BoundingBox(0, 0, 0, 1, 0.875, 1))
                : block.getCollisionShape().getBoundingBoxes();
        for (BoundingBox box : boxes) {
            float[] min = {within(box.getMinX()), within(box.getMinY()), within(box.getMinZ())};
            float[] max = {within(box.getMaxX()), within(box.getMaxY()), within(box.getMaxZ())};
            for (int s = 0; s < SIDES.length; s++) {
                float[] side = SIDES[s];
                if (onEdge(side, min, max)) {
                    Material next = block.getWorld().getType(x + (int) side[0], y + (int) side[1], z + (int) side[2]);
                    if (next.isOccluding() || liquid && next == material) {
                        continue;
                    }
                }
                float[][] corners = new float[4][];
                float[][] uv = new float[4][];
                for (int i = 0; i < 4; i++) {
                    float cx = side[4 + i * 3] == 1 ? max[0] : min[0];
                    float cy = side[5 + i * 3] == 1 ? max[1] : min[1];
                    float cz = side[6 + i * 3] == 1 ? max[2] : min[2];
                    corners[i] = new float[]{x + cx, y + cy, z + cz};
                    uv[i] = uv(s, cx, cy, cz);
                }
                Textures.Tile tile = look == null ? null : look.faces()[s];
                int color = tile == null ? flat(data.getMapColor(), side[3] * light, x, y, z) : gray(side[3] * light);
                surfaces.add(new Photo.Surface(corners, tile, uv, color, fog));
            }
        }
    }

    private static float within(double edge) {
        return (float) Math.clamp(edge, 0, 1);
    }

    private static boolean onEdge(float[] side, float[] min, float[] max) {
        for (int axis = 0; axis < 3; axis++) {
            if (side[axis] == 1 && max[axis] >= 1 || side[axis] == -1 && min[axis] <= 0) {
                return true;
            }
        }
        return false;
    }

    private static float[] uv(int side, float x, float y, float z) {
        return switch (side) {
            case 0 -> new float[]{x, z};
            case 1 -> new float[]{x, 1 - y};
            case 2 -> new float[]{1 - x, 1 - y};
            case 3 -> new float[]{1 - z, 1 - y};
            case 4 -> new float[]{z, 1 - y};
            default -> new float[]{x, 1 - z};
        };
    }

    private static int gray(float light) {
        int level = Math.round(Math.min(1f, light) * 255);
        return level << 16 | level << 8 | level;
    }

    // a bit of noise per block, else a floor is one flat sheet
    private static int flat(Color color, float light, int x, int y, int z) {
        float noise = 1f + (Math.floorMod((x * 73856093) ^ (y * 19349663) ^ (z * 83492791), 13) - 6) / 100f;
        int red = Math.min(255, Math.round(color.getRed() * light * noise));
        int green = Math.min(255, Math.round(color.getGreen() * light * noise));
        int blue = Math.min(255, Math.round(color.getBlue() * light * noise));
        return red << 16 | green << 8 | blue;
    }
}
