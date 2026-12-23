package org.jan1k.displaymotion.mcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import org.jan1k.displaymotion.Animation;
import org.jan1k.displaymotion.Ease;
import org.jan1k.displaymotion.Pose;
import org.jan1k.displaymotion.paper.DisplayMotion;
import org.jan1k.displaymotion.paper.ModelBuilder;
import org.jan1k.displaymotion.paper.MotionDisplay;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

// the models that are in the world. main thread only
final class Studio {

    private static final double DEFAULT_DISTANCE = 4;
    private static final int RISE_TICKS = 40;
    private static final int POP_TICKS = 8;
    private static final Pose HIDDEN = Pose.IDENTITY.withOffset(0f, 0.4f, 0f).withScale(0f);
    private static final Animation[] RISE = IntStream.rangeClosed(1, RISE_TICKS + 1)
            .mapToObj(start -> Animation.keyframes()
                    .at(0, HIDDEN)
                    .at(start, HIDDEN)
                    .at(start + POP_TICKS, Pose.IDENTITY, Ease.BACK_OUT)
                    .build())
            .toArray(Animation[]::new);

    private record Piece(MotionDisplay display, Set<String> names) {
    }

    // moves: what plays on each group or part, the null key is the whole model
    record Model(Design design, Location at, List<Piece> pieces, Map<String, Animation> moves) {
    }

    private final DisplayMotion motion;
    private final Map<String, Model> models = new LinkedHashMap<>();

    Studio(DisplayMotion motion) {
        this.motion = motion;
    }

    Model build(String name, Design design, JsonObject where) {
        Model old = models.get(name);
        Location at = where != null ? place(where) : old != null ? old.at() : place(new JsonObject());
        List<Piece> pieces = new ArrayList<>();
        try {
            for (Design.Bin bin : design.bins(ModelBuilder.MAX_PARTS)) {
                pieces.add(spawn(at, design, bin));
            }
        } catch (RuntimeException e) {
            pieces.forEach(piece -> piece.display().remove());
            throw e;
        }
        remove(name);
        Model model = new Model(design, at, pieces, new HashMap<>());
        models.put(name, model);
        return model;
    }

    private Piece spawn(Location at, Design design, Design.Bin bin) {
        ModelBuilder model = motion.model(at);
        Set<String> names = new HashSet<>();
        for (Design.Group group : bin.groups()) {
            model.group(group.name(), design.local(group.pos(), group.rot(), group.parent()), group.parent());
            names.add(group.name());
        }
        for (Design.Leaf leaf : bin.leaves()) {
            Pose pose = design.local(leaf.pos(), leaf.rot(), leaf.group());
            Color color = Color.fromARGB(leaf.argb());
            if (leaf.box()) {
                model.box(leaf.name(), color, pose.withScale(leaf.size()[0], leaf.size()[1], leaf.size()[2]), leaf.group());
            } else {
                model.face(leaf.name(), color, pose.withScale(leaf.size()[0], leaf.size()[1], 1f), leaf.group());
            }
            names.add(leaf.name());
        }
        MotionDisplay display = model.spawn().brightness(new Display.Brightness(15, 15));
        assemble(display, design, bin);
        return new Piece(display, names);
    }

    // the model prints itself from the ground up, so you can watch it being made
    private static void assemble(MotionDisplay display, Design design, Design.Bin bin) {
        float low = Float.MAX_VALUE;
        float high = -Float.MAX_VALUE;
        for (Design.Leaf leaf : design.leaves()) {
            low = Math.min(low, leaf.pos()[1]);
            high = Math.max(high, leaf.pos()[1]);
        }
        for (Design.Leaf leaf : bin.leaves()) {
            display.play(leaf.name(), RISE[Math.round((leaf.pos()[1] - low) / Math.max(0.01f, high - low) * RISE_TICKS)]);
        }
    }

    void animate(String name, String target, Animation animation) {
        Model model = model(name);
        boolean found = false;
        for (Piece piece : model.pieces()) {
            if (target == null) {
                piece.display().play(animation);
                found = true;
            } else if (piece.names().contains(target)) {
                piece.display().play(target, animation);
                found = true;
            }
        }
        if (!found) {
            throw new IllegalArgumentException("'" + name + "' has no group or part named '" + target + "'");
        }
        model.moves().put(target, animation);
    }

    Model model(String name) {
        Model model = models.get(name);
        if (model == null) {
            throw new IllegalArgumentException("there is no model '" + name + "', there is " + models.keySet());
        }
        return model;
    }

    String remove(String name) {
        if (name == null) {
            int count = models.size();
            new ArrayList<>(models.keySet()).forEach(this::remove);
            return "removed " + count + " models";
        }
        Model model = models.remove(name);
        if (model == null) {
            return "there was no model '" + name + "'";
        }
        model.pieces().forEach(piece -> piece.display().remove());
        return "removed " + name;
    }

    JsonObject status() {
        JsonObject status = new JsonObject();
        JsonArray players = new JsonArray();
        for (Player player : Bukkit.getOnlinePlayers()) {
            players.add(describe(player.getName(), player.getLocation()));
        }
        status.add("players", players);
        JsonArray built = new JsonArray();
        models.forEach((name, model) -> {
            JsonObject json = describe(name, model.at());
            json.addProperty("faces", model.design().faces());
            built.add(json);
        });
        status.add("models", built);
        return status;
    }

    private static JsonObject describe(String name, Location at) {
        JsonObject json = new JsonObject();
        json.addProperty("name", name);
        json.addProperty("world", at.getWorld().getName());
        json.addProperty("x", Math.round(at.getX() * 100) / 100.0);
        json.addProperty("y", Math.round(at.getY() * 100) / 100.0);
        json.addProperty("z", Math.round(at.getZ() * 100) / 100.0);
        json.addProperty("yaw", Math.round(at.getYaw()));
        return json;
    }

    private static Location place(JsonObject where) {
        if (where.has("x")) {
            World world = where.has("world") ? Bukkit.getWorld(where.get("world").getAsString()) : Bukkit.getWorlds().getFirst();
            if (world == null) {
                throw new IllegalArgumentException("there is no world " + where.get("world"));
            }
            float yaw = where.has("yaw") ? where.get("yaw").getAsFloat() : 0f;
            return new Location(world, where.get("x").getAsDouble(), where.get("y").getAsDouble(), where.get("z").getAsDouble(), yaw, 0f);
        }
        Player player = where.has("player") ? Bukkit.getPlayerExact(where.get("player").getAsString())
                : Bukkit.getOnlinePlayers().stream().findFirst().orElse(null);
        if (player == null) {
            throw new IllegalArgumentException("that player is not online, ask them to join or give x, y and z in 'at'");
        }
        double distance = where.has("distance") ? where.get("distance").getAsDouble() : DEFAULT_DISTANCE;
        Location feet = player.getLocation();
        Vector forward = new Vector(-Math.sin(Math.toRadians(feet.getYaw())), 0, Math.cos(Math.toRadians(feet.getYaw())));
        Location at = feet.clone().add(forward.multiply(distance));
        at.setYaw(feet.getYaw() + 180f);
        at.setPitch(0f);
        // a flying player should not leave the model in the air
        RayTraceResult ground = at.getWorld().rayTraceBlocks(at.clone().add(0, 1, 0), new Vector(0, -1, 0), 32,
                FluidCollisionMode.ALWAYS, true);
        if (ground != null) {
            at.setY(ground.getHitPosition().getY());
        }
        return at;
    }

    void close() {
        remove(null);
    }
}
