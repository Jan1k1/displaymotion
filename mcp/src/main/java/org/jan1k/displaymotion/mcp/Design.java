package org.jan1k.displaymotion.mcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.jan1k.displaymotion.Pose;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

// the json of the build tool turned into groups, boxes and faces. no bukkit in here so it can be tested
record Design(Map<String, Group> groups, List<Leaf> leaves) {

    static final int BOX_PARTS = 7;
    private static final int MAX_TOTAL_PARTS = 6000;
    private static final float MAX_REACH = 64f;
    // front, back, right, left, top, bottom. same light as ModelBuilder.box
    private static final float[] SHADE = {0.9f, 0.68f, 0.78f, 0.74f, 1f, 0.55f};

    record Group(String name, String parent, float[] pos, float[] rot) {
    }

    record Leaf(String name, String group, boolean box, float[] pos, float[] rot, float[] size, int argb) {
        int parts() {
            return box ? BOX_PARTS : 1;
        }
    }

    record Bin(List<Group> groups, List<Leaf> leaves) {
    }

    static Design parse(JsonObject args) {
        Map<String, Group> groups = new LinkedHashMap<>();
        Set<String> names = new HashSet<>();
        for (JsonElement element : array(args, "groups")) {
            JsonObject json = element.getAsJsonObject();
            String name = name(json.get("name").getAsString(), names);
            String parent = text(json, "parent", null);
            if (parent != null && !groups.containsKey(parent)) {
                throw new IllegalArgumentException("group '" + name + "': list its parent '" + parent + "' before it");
            }
            groups.put(name, new Group(name, parent, vector(json, "pos", 3, null), vector(json, "rot", 3, new float[3])));
        }
        List<Leaf> leaves = new ArrayList<>();
        int index = 0;
        for (JsonElement element : array(args, "parts")) {
            JsonObject json = element.getAsJsonObject();
            String type = text(json, "type", "box");
            String name = name(text(json, "name", "part" + index++), names);
            String group = text(json, "group", null);
            if (group != null && !groups.containsKey(group)) {
                throw new IllegalArgumentException("part '" + name + "': there is no group '" + group + "', add it to groups");
            }
            float[] pos = vector(json, "pos", 3, null);
            float[] rot = vector(json, "rot", 3, new float[3]);
            switch (type) {
                case "box" -> leaves.add(new Leaf(name, group, true, pos, rot, size(json, 3), color(text(json, "color", null), name)));
                case "face" -> {
                    float[] size = size(json, 2);
                    leaves.add(new Leaf(name, group, false, pos, rot, new float[]{size[0], size[1], 0f},
                            color(text(json, "color", null), name)));
                }
                case "pixels" -> {
                    groups.put(name, new Group(name, group, pos, rot));
                    pixels(json, name, pos, leaves);
                }
                default -> throw new IllegalArgumentException("part '" + name + "': type is box, face or pixels, not " + type);
            }
        }
        if (leaves.isEmpty()) {
            throw new IllegalArgumentException("there is nothing to build, parts is empty");
        }
        int total = leaves.stream().mapToInt(Leaf::parts).sum();
        if (total > MAX_TOTAL_PARTS) {
            throw new IllegalArgumentException("that is " + total + " parts, the limit is " + MAX_TOTAL_PARTS + ". use pixels or fewer boxes");
        }
        return new Design(groups, leaves);
    }

    // same colored pixels merge into rectangles, and a side only gets a face where something can see it
    private static void pixels(JsonObject json, String name, float[] center, List<Leaf> leaves) {
        JsonArray rows = array(json, "rows");
        JsonObject palette = json.has("palette") ? json.getAsJsonObject("palette") : new JsonObject();
        float pixel = number(json, "pixel", 0.0625f);
        float depth = number(json, "depth", pixel);
        if (!(pixel > 0f && pixel <= 4f) || !(depth >= 0f && depth <= 8f)) {
            throw new IllegalArgumentException("'" + name + "': pixel is above 0 and depth is 0 or more");
        }
        int height = rows.size();
        int width = 0;
        for (JsonElement row : rows) {
            width = Math.max(width, row.getAsString().length());
        }
        if (width == 0 || width > 128 || height > 128) {
            throw new IllegalArgumentException("'" + name + "': rows go from 1x1 up to 128x128");
        }
        char[][] grid = new char[height][width];
        for (int y = 0; y < height; y++) {
            String row = rows.get(y).getAsString();
            for (int x = 0; x < width; x++) {
                char c = x < row.length() ? row.charAt(x) : '.';
                grid[y][x] = c == ' ' ? '.' : c;
            }
        }
        boolean[][] used = new boolean[height][width];
        int count = 0;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                char c = grid[y][x];
                if (c == '.' || used[y][x]) {
                    continue;
                }
                int w = 1;
                while (x + w < width && grid[y][x + w] == c && !used[y][x + w]) {
                    w++;
                }
                int h = 1;
                while (y + h < height && run(grid[y + h], used[y + h], x, w, c)) {
                    h++;
                }
                for (int dy = 0; dy < h; dy++) {
                    for (int dx = 0; dx < w; dx++) {
                        used[y + dy][x + dx] = true;
                    }
                }
                int rgb = color(palette.has(String.valueOf(c)) ? palette.get(String.valueOf(c)).getAsString() : null, name + " '" + c + "'");
                float left = center[0] + (x - width / 2f) * pixel;
                float top = center[1] + (height / 2f - y) * pixel;
                float across = w * pixel;
                float down = h * pixel;
                float midX = left + across / 2f;
                float midY = top - down / 2f;
                float z = center[2];
                String base = name + "." + count++;
                leaves.add(face(base + "f", name, midX, midY, z + depth / 2f, 0f, 0f, across, down, shaded(rgb, 0)));
                if (depth == 0f) {
                    continue;
                }
                leaves.add(face(base + "b", name, midX, midY, z - depth / 2f, 0f, 180f, across, down, shaded(rgb, 1)));
                if (open(grid, x + w, y, 1, h)) {
                    leaves.add(face(base + "r", name, left + across, midY, z, 0f, 90f, depth, down, shaded(rgb, 2)));
                }
                if (open(grid, x - 1, y, 1, h)) {
                    leaves.add(face(base + "l", name, left, midY, z, 0f, -90f, depth, down, shaded(rgb, 3)));
                }
                if (open(grid, x, y - 1, w, 1)) {
                    leaves.add(face(base + "t", name, midX, top, z, -90f, 0f, across, depth, shaded(rgb, 4)));
                }
                if (open(grid, x, y + h, w, 1)) {
                    leaves.add(face(base + "u", name, midX, top - down, z, 90f, 0f, across, depth, shaded(rgb, 5)));
                }
            }
        }
        if (count == 0) {
            throw new IllegalArgumentException("'" + name + "': every pixel is empty");
        }
    }

    private static boolean run(char[] row, boolean[] used, int x, int width, char c) {
        for (int i = x; i < x + width; i++) {
            if (row[i] != c || used[i]) {
                return false;
            }
        }
        return true;
    }

    private static boolean open(char[][] grid, int x, int y, int width, int height) {
        for (int dy = y; dy < y + height; dy++) {
            for (int dx = x; dx < x + width; dx++) {
                if (dy < 0 || dy >= grid.length || dx < 0 || dx >= grid[0].length || grid[dy][dx] == '.') {
                    return true;
                }
            }
        }
        return false;
    }

    private static Leaf face(String name, String group, float x, float y, float z, float pitch, float yaw,
                             float width, float height, int argb) {
        return new Leaf(name, group, false, new float[]{x, y, z}, new float[]{pitch, yaw, 0f}, new float[]{width, height, 0f}, argb);
    }

    static int shaded(int argb, int side) {
        float light = SHADE[side];
        int r = Math.round((argb >> 16 & 255) * light);
        int g = Math.round((argb >> 8 & 255) * light);
        int b = Math.round((argb & 255) * light);
        return 0xff000000 | r << 16 | g << 8 | b;
    }

    // a model holds 256 parts, so a big build becomes a few models at the same spot. each gets the groups it needs
    List<Bin> bins(int limit) {
        List<Bin> bins = new ArrayList<>();
        Set<String> in = new HashSet<>();
        Bin bin = new Bin(new ArrayList<>(), new ArrayList<>());
        int used = 0;
        for (Leaf leaf : leaves) {
            List<Group> missing = missing(leaf.group(), in);
            if (used + missing.size() + leaf.parts() > limit) {
                bins.add(bin);
                bin = new Bin(new ArrayList<>(), new ArrayList<>());
                in.clear();
                used = 0;
                missing = missing(leaf.group(), in);
            }
            for (Group group : missing) {
                bin.groups().add(group);
                in.add(group.name());
            }
            bin.leaves().add(leaf);
            used += missing.size() + leaf.parts();
        }
        bins.add(bin);
        return bins;
    }

    private List<Group> missing(String name, Set<String> in) {
        List<Group> chain = new ArrayList<>();
        while (name != null && !in.contains(name)) {
            Group group = groups.get(name);
            chain.addFirst(group);
            name = group.parent();
        }
        return chain;
    }

    // where a part or group sits inside its group
    Pose local(float[] pos, float[] rot, String group) {
        float[] origin = group == null ? new float[3] : groups.get(group).pos();
        return Pose.IDENTITY.withOffset(pos[0] - origin[0], pos[1] - origin[1], pos[2] - origin[2])
                .withRotation(rot[0], rot[1], rot[2]);
    }

    int faces() {
        return leaves.stream().mapToInt(leaf -> leaf.box() ? 6 : 1).sum();
    }

    // half width and height of an upright box around the model, for clicks and photos
    float[] bounds() {
        float wide = 0.25f;
        float high = 0.5f;
        for (Leaf leaf : leaves) {
            float reach = Math.max(leaf.size()[0], leaf.size()[2]) / 2f;
            wide = Math.max(wide, Math.max(Math.abs(leaf.pos()[0]), Math.abs(leaf.pos()[2])) + reach);
            high = Math.max(high, leaf.pos()[1] + leaf.size()[1] / 2f);
        }
        return new float[]{wide, high};
    }

    private static String name(String name, Set<String> taken) {
        if (name.isBlank() || name.indexOf('.') >= 0) {
            throw new IllegalArgumentException("'" + name + "' is not a name, use letters, numbers, - and _");
        }
        if (!taken.add(name)) {
            throw new IllegalArgumentException("there are two things named '" + name + "'");
        }
        return name;
    }

    private static float[] size(JsonObject json, int count) {
        float[] size = vector(json, "size", count, null);
        for (float side : size) {
            if (!(side >= 0f && side <= MAX_REACH)) {
                throw new IllegalArgumentException("size is 0 to " + (int) MAX_REACH + " blocks, got " + side);
            }
        }
        return size;
    }

    static float[] vector(JsonObject json, String key, int count, float[] fallback) {
        if (!json.has(key)) {
            if (fallback == null) {
                throw new IllegalArgumentException("'" + key + "' is missing in " + shorten(json));
            }
            return fallback;
        }
        JsonArray values = json.getAsJsonArray(key);
        if (values.size() != count) {
            throw new IllegalArgumentException("'" + key + "' needs " + count + " numbers in " + shorten(json));
        }
        float[] vector = new float[count];
        for (int i = 0; i < count; i++) {
            vector[i] = values.get(i).getAsFloat();
            if (!Float.isFinite(vector[i]) || Math.abs(vector[i]) > 36_000f) {
                throw new IllegalArgumentException("bad number in '" + key + "' of " + shorten(json));
            }
        }
        return vector;
    }

    private static String shorten(JsonObject json) {
        String text = json.toString();
        return text.length() > 160 ? text.substring(0, 160) + "..." : text;
    }

    static int color(String hex, String where) {
        if (hex == null || !hex.matches("#[0-9a-fA-F]{6}")) {
            throw new IllegalArgumentException("'" + where + "' needs a color like #c0392b, got " + hex);
        }
        return 0xff000000 | Integer.parseInt(hex.substring(1), 16);
    }

    private static JsonArray array(JsonObject json, String key) {
        return json.has(key) ? json.getAsJsonArray(key) : new JsonArray();
    }

    private static String text(JsonObject json, String key, String fallback) {
        return json.has(key) && !json.get(key).isJsonNull() ? json.get(key).getAsString() : fallback;
    }

    private static float number(JsonObject json, String key, float fallback) {
        return json.has(key) ? json.get(key).getAsFloat() : fallback;
    }
}
