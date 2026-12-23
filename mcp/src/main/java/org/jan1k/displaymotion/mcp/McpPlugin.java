package org.jan1k.displaymotion.mcp;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.PacketEventsAPI;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.retrooper.packetevents.factory.spigot.SpigotPacketEventsBuilder;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.jan1k.displaymotion.Animation;
import org.jan1k.displaymotion.Ease;
import org.jan1k.displaymotion.KeyframeBuilder;
import org.jan1k.displaymotion.Pose;
import org.jan1k.displaymotion.paper.DisplayMotion;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

public final class McpPlugin extends JavaPlugin implements McpServer.Tools {

    private PacketEventsAPI<?> packetEvents;
    private DisplayMotion motion;
    private Studio studio;
    private McpServer server;

    @Override
    public void onLoad() {
        packetEvents = SpigotPacketEventsBuilder.build(this);
        packetEvents.getSettings()
                .checkForUpdates(false)
                .bStats(false)
                .debug(false)
                .reEncodeByDefault(false);
        PacketEvents.setAPI(packetEvents);
        packetEvents.load();
    }

    @Override
    public void onEnable() {
        packetEvents.init();
        saveDefaultConfig();
        String token = getConfig().getString("token", "");
        if (token.isBlank()) {
            byte[] bytes = new byte[24];
            new SecureRandom().nextBytes(bytes);
            token = HexFormat.of().formatHex(bytes);
            getConfig().set("token", token);
            saveConfig();
        }
        motion = DisplayMotion.create(this, false);
        studio = new Studio(motion);
        try {
            server = new McpServer(getConfig().getInt("port", 25599), token, getPluginMeta().getVersion(), this);
            String url = "http://127.0.0.1:" + server.port() + "/mcp";
            // not in the log, people paste their logs when they ask for help
            Files.writeString(getDataFolder().toPath().resolve("connect.txt"),
                    "claude mcp add --scope user --transport http displaymotion " + url + " --header \"Authorization: Bearer " + token + "\"\n");
            getLogger().info("MCP is on " + url + ", the connect command is in plugins/DisplayMotionMCP/connect.txt");
        } catch (IOException e) {
            getLogger().severe("could not start the MCP server: " + e.getMessage() + ", is the port taken? see config.yml");
        }
    }

    @Override
    public void onDisable() {
        if (server != null) {
            server.stop();
        }
        if (studio != null) {
            studio.close();
        }
        if (motion != null) {
            motion.close();
        }
        if (packetEvents != null) {
            packetEvents.terminate();
        }
    }

    @Override
    public JsonArray list() {
        return JsonParser.parseString(resource("tools.json")).getAsJsonArray();
    }

    @Override
    public JsonArray call(String tool, JsonObject args) throws Exception {
        String name = args.has("name") ? args.get("name").getAsString() : null;
        if (name != null && !name.matches("[a-z0-9_-]{1,32}")) {
            throw new IllegalArgumentException("a model name is 1 to 32 of a-z, 0-9, - and _");
        }
        return switch (tool) {
            case "guide" -> McpServer.text(resource("guide.md"));
            case "status" -> McpServer.text(onMain(() -> studio.status()).toString());
            case "build" -> build(require(name), args);
            case "animate" -> {
                Animation animation = animation(args);
                String target = args.has("target") ? args.get("target").getAsString() : null;
                onMain(() -> {
                    studio.animate(require(name), target, animation);
                    return null;
                });
                yield McpServer.text("playing on " + (target == null ? name : name + " " + target) + ", preview with a tick shows the pose");
            }
            case "preview" -> {
                Studio.Model model = onMain(() -> studio.model(require(name)));
                String view = args.has("view") ? args.get("view").getAsString() : "angle";
                Map<String, Animation> moves = args.has("tick") ? new HashMap<>(model.moves()) : Collections.emptyMap();
                if (args.has("step")) {
                    int step = args.get("step").getAsInt() - 1;
                    if (step < 0 || step >= model.clicks().steps.size()) {
                        throw new IllegalArgumentException("there are " + model.clicks().steps.size() + " click steps");
                    }
                    moves = new HashMap<>(model.moves());
                    for (Studio.Move move : model.clicks().steps.get(step)) {
                        moves.put(move.target(), move.animation());
                    }
                }
                int tick = args.has("tick") ? args.get("tick").getAsInt() : 0;
                yield picture(new JsonArray(), Preview.png(Preview.render(model.design(), view, moves, tick)));
            }
            case "onclick" -> {
                List<List<Studio.Move>> steps = steps(args);
                onMain(() -> {
                    studio.onClick(require(name), steps);
                    return null;
                });
                yield McpServer.text("players can click " + name + " now, " + steps.size() + " steps. try it with click");
            }
            case "click" -> McpServer.text(onMain(() -> studio.press(require(name))));
            case "photo" -> photo(require(name), args.has("player") ? args.get("player").getAsString() : null);
            case "remove" -> McpServer.text(onMain(() -> studio.remove(name)));
            default -> throw new IllegalArgumentException("there is no tool " + tool);
        };
    }

    private JsonArray build(String name, JsonObject args) throws Exception {
        Design design = Design.parse(args);
        JsonObject where = args.has("at") ? args.getAsJsonObject("at") : null;
        onMain(() -> studio.build(name, design, where));
        // kept so the build is not gone for good after a restart, and you can copy it into your own plugin
        Path builds = Files.createDirectories(getDataFolder().toPath().resolve("builds"));
        Files.writeString(builds.resolve(name + ".json"), args.toString());
        String note = design.faces() > 1500 ? " that is a lot, players with a weak pc will feel it." : "";
        return picture(McpServer.text("built " + name + ": " + design.faces() + " faces." + note), Preview.png(Preview.render(design, "angle")));
    }

    private JsonArray photo(String name, String only) throws Exception {
        Path folder = getDataFolder().toPath().resolve("textures").toAbsolutePath();
        Photo.Shot shot;
        boolean textured;
        try (Textures textures = Textures.open(folder)) {
            textured = textures != null;
            shot = onMain(() -> {
                Player player = only != null ? getServer().getPlayerExact(only)
                        : getServer().getOnlinePlayers().stream().findFirst().orElse(null);
                return studio.shot(name, player, textures);
            });
        }
        byte[] png = Preview.png(Photo.render(shot, 1280, 720));
        Path photos = Files.createDirectories(getDataFolder().toPath().resolve("photos"));
        Path file = Files.write(photos.resolve(name + ".png"), png).toAbsolutePath();
        String note = textured ? "" : ". flat colors only, for real textures put a minecraft client jar "
                + "(.minecraft/versions/x/x.jar) into " + folder;
        return picture(McpServer.text("photo of " + name + ", also saved to " + file
                + ". if the user can not see tool pictures, send them that file" + note), png);
    }

    private List<List<Studio.Move>> steps(JsonObject args) {
        List<List<Studio.Move>> steps = new ArrayList<>();
        for (JsonElement step : args.getAsJsonArray("steps")) {
            List<Studio.Move> moves = new ArrayList<>();
            for (JsonElement element : step.getAsJsonArray()) {
                JsonObject move = element.getAsJsonObject();
                int ticks = 0;
                for (JsonElement frame : move.getAsJsonArray("keyframes")) {
                    ticks = Math.max(ticks, frame.getAsJsonObject().get("tick").getAsInt());
                }
                String target = move.has("target") ? move.get("target").getAsString() : null;
                moves.add(new Studio.Move(target, animation(move), ticks));
            }
            steps.add(moves);
        }
        if (steps.isEmpty()) {
            throw new IllegalArgumentException("steps is empty");
        }
        return steps;
    }

    private static JsonArray picture(JsonArray content, byte[] png) {
        JsonObject image = new JsonObject();
        image.addProperty("type", "image");
        image.addProperty("data", Base64.getEncoder().encodeToString(png));
        image.addProperty("mimeType", "image/png");
        content.add(image);
        return content;
    }

    private static Animation animation(JsonObject args) {
        KeyframeBuilder frames = Animation.keyframes();
        for (JsonElement element : args.getAsJsonArray("keyframes")) {
            JsonObject frame = element.getAsJsonObject();
            float[] pos = Design.vector(frame, "pos", 3, new float[3]);
            float[] rot = Design.vector(frame, "rot", 3, new float[3]);
            float[] scale = Design.vector(frame, "scale", 3, new float[]{1f, 1f, 1f});
            Pose pose = Pose.IDENTITY.withOffset(pos[0], pos[1], pos[2]).withRotation(rot[0], rot[1], rot[2])
                    .withScale(scale[0], scale[1], scale[2]);
            Ease ease = frame.has("ease") ? Ease.valueOf(frame.get("ease").getAsString().toUpperCase(Locale.ROOT)) : Ease.LINEAR;
            frames.at(frame.get("tick").getAsInt(), pose, ease);
        }
        Animation animation = frames.build();
        return args.has("loop") && args.get("loop").getAsBoolean() ? animation.loop() : animation;
    }

    private static String require(String name) {
        if (name == null) {
            throw new IllegalArgumentException("'name' is missing");
        }
        return name;
    }

    private <T> T onMain(Callable<T> task) throws Exception {
        try {
            return getServer().getScheduler().callSyncMethod(this, task).get(20, TimeUnit.SECONDS);
        } catch (ExecutionException e) {
            throw e.getCause() instanceof Exception cause ? cause : e;
        }
    }

    private String resource(String name) {
        try (InputStream in = getResource(name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("the jar is broken, " + name + " is missing", e);
        }
    }
}
