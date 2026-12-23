package org.jan1k.displaymotion.mcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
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
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

public final class McpPlugin extends JavaPlugin implements McpServer.Tools {

    private DisplayMotion motion;
    private Studio studio;
    private McpServer server;

    @Override
    public void onEnable() {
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
                    "claude mcp add --transport http displaymotion " + url + " --header \"Authorization: Bearer " + token + "\"\n");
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
                yield picture(new JsonArray(), model.design(), view, moves, args.has("tick") ? args.get("tick").getAsInt() : 0);
            }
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
        return picture(McpServer.text("built " + name + ": " + design.faces() + " faces." + note), design, "angle", Collections.emptyMap(), 0);
    }

    private static JsonArray picture(JsonArray content, Design design, String view, Map<String, Animation> moves, int tick) {
        JsonObject image = new JsonObject();
        image.addProperty("type", "image");
        image.addProperty("data", Base64.getEncoder().encodeToString(Preview.png(design, view, moves, tick)));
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
