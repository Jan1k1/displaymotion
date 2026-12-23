package org.jan1k.displaymotion.mcp;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

// block pictures out of a minecraft client jar, mojang does not let us ship them
final class Textures implements AutoCloseable {

    record Tile(int width, int height, int[] argb) {
    }

    // faces go up, south, north, east, west, down. cross is a plant or a torch, two flat quads instead of a box
    record Look(Tile[] faces, boolean cross) {
    }

    private static final String[] COMPASS = {"north", "east", "south", "west"};

    private final ZipFile jar;
    private final Map<String, Look> looks = new HashMap<>();
    private final Map<String, Tile> tiles = new HashMap<>();

    Textures(Path file) throws IOException {
        jar = new ZipFile(file.toFile());
    }

    // the newest jar or zip in the folder, null when there is none
    static Textures open(Path folder) throws IOException {
        Files.createDirectories(folder);
        try (Stream<Path> files = Files.list(folder)) {
            Path file = files.filter(path -> path.toString().endsWith(".jar") || path.toString().endsWith(".zip"))
                    .max(Path::compareTo).orElse(null);
            return file == null ? null : new Textures(file);
        }
    }

    // state like minecraft:oak_log[axis=y], null when the jar does not know it
    Look look(String state) {
        if (!looks.containsKey(state)) {
            looks.put(state, load(state));
        }
        return looks.get(state);
    }

    private Look load(String state) {
        int open = state.indexOf('[');
        String id = state.substring(state.indexOf(':') + 1, open < 0 ? state.length() : open);
        List<String> properties = open < 0 ? List.of() : List.of(state.substring(open + 1, state.length() - 1).split(","));
        JsonObject block = json("blockstates/" + id);
        if (block == null) {
            return null;
        }
        JsonElement pick = null;
        if (block.has("variants")) {
            for (Map.Entry<String, JsonElement> variant : block.getAsJsonObject("variants").entrySet()) {
                if (variant.getKey().isEmpty() || properties.containsAll(List.of(variant.getKey().split(",")))) {
                    pick = variant.getValue();
                    break;
                }
            }
        } else if (block.has("multipart")) {
            pick = block.getAsJsonArray("multipart").get(0).getAsJsonObject().get("apply");
        }
        if (pick == null) {
            return null;
        }
        JsonObject variant = pick.isJsonArray() ? pick.getAsJsonArray().get(0).getAsJsonObject() : pick.getAsJsonObject();
        Map<String, String> names = names(variant.get("model").getAsString());

        Tile plant = pick(names, "cross", "crop", "torch");
        if (plant != null) {
            return new Look(new Tile[]{plant, plant, plant, plant, plant, plant}, true);
        }
        int turns = variant.has("y") ? variant.get("y").getAsInt() / 90 : 0;
        Tile[] faces = new Tile[6];
        faces[0] = pick(names, "up", "top", "end", "all", "texture", "pattern", "side", "particle");
        faces[5] = pick(names, "down", "bottom", "end", "all", "texture", "pattern", "side", "particle");
        int[] compass = {2, 0, 1, 3};
        for (int i = 0; i < 4; i++) {
            String side = COMPASS[Math.floorMod(compass[i] - turns, 4)];
            faces[i + 1] = pick(names, side, side.equals("north") ? "front" : side, "side", "all", "texture", "pattern", "particle");
            if (faces[i + 1] != null && names.containsKey("overlay")) {
                faces[i + 1] = over(faces[i + 1], pick(names, "overlay"));
            }
        }
        for (Tile face : faces) {
            if (face == null) {
                return null;
            }
        }
        return new Look(faces, false);
    }

    // the textures of a model and its parents, the child wins
    private Map<String, String> names(String model) {
        Map<String, String> names = new HashMap<>();
        while (model != null) {
            JsonObject json = json("models/" + model.substring(model.indexOf(':') + 1));
            if (json == null) {
                break;
            }
            if (json.has("textures")) {
                json.getAsJsonObject("textures").entrySet().forEach(entry -> names.putIfAbsent(entry.getKey(),
                        entry.getValue().isJsonObject() ? entry.getValue().getAsJsonObject().get("sprite").getAsString()
                                : entry.getValue().getAsString()));
            }
            model = json.has("parent") ? json.get("parent").getAsString() : null;
        }
        return names;
    }

    private Tile pick(Map<String, String> names, String... keys) {
        for (String key : keys) {
            String name = names.get(key);
            for (int i = 0; i < 8 && name != null && name.startsWith("#"); i++) {
                name = names.get(name.substring(1));
            }
            if (name != null && !name.startsWith("#")) {
                Tile tile = tile(name.substring(name.indexOf(':') + 1));
                if (tile != null) {
                    return tile;
                }
            }
        }
        return null;
    }

    private Tile tile(String name) {
        if (!tiles.containsKey(name)) {
            tiles.put(name, read(name));
        }
        return tiles.get(name);
    }

    private Tile read(String name) {
        ZipEntry entry = jar.getEntry("assets/minecraft/textures/" + name + ".png");
        if (entry == null) {
            return null;
        }
        try (InputStream in = jar.getInputStream(entry)) {
            BufferedImage image = ImageIO.read(in);
            int width = image.getWidth();
            // an animated one is a tall strip, the first frame is enough
            int height = Math.min(width, image.getHeight());
            int[] argb = image.getRGB(0, 0, width, height, null, 0, width);
            int tint = tint(name.substring(name.lastIndexOf('/') + 1));
            for (int i = 0; i < argb.length; i++) {
                argb[i] = argb[i] & 0xff000000 | Photo.times(argb[i], tint);
            }
            return new Tile(width, height, argb);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Tile over(Tile base, Tile top) {
        if (top == null || top.argb().length != base.argb().length) {
            return base;
        }
        int[] argb = base.argb().clone();
        for (int i = 0; i < argb.length; i++) {
            if (top.argb()[i] >>> 24 > 127) {
                argb[i] = top.argb()[i];
            }
        }
        return new Tile(base.width(), base.height(), argb);
    }

    // the grey ones get their color from the biome in game, here they all get the plains one
    private static int tint(String name) {
        return switch (name) {
            case "grass_block_top", "grass_block_side_overlay", "short_grass", "tall_grass_bottom", "tall_grass_top",
                 "fern", "large_fern_bottom", "large_fern_top", "sugar_cane" -> 0x91bd59;
            case "oak_leaves", "jungle_leaves", "acacia_leaves", "dark_oak_leaves", "mangrove_leaves", "vine" -> 0x77ab2f;
            case "birch_leaves" -> 0x80a755;
            case "spruce_leaves" -> 0x619961;
            case "lily_pad" -> 0x208030;
            case "water_still" -> 0x3f76e4;
            default -> 0xffffff;
        };
    }

    private JsonObject json(String name) {
        ZipEntry entry = jar.getEntry("assets/minecraft/" + name + ".json");
        if (entry == null) {
            return null;
        }
        try (InputStreamReader in = new InputStreamReader(jar.getInputStream(entry), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(in).getAsJsonObject();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void close() throws IOException {
        jar.close();
    }
}
