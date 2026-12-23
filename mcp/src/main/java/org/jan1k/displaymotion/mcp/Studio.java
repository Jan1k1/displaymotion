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
    record Model(Design design, Location at, List<Piece> pieces, Map<String, Animation> moves, Clicks clicks) {
    }

    record Move(String target, Animation animation, int ticks) {
    }

    // every click plays the next step
    static final class Clicks {
        List<List<Move>> steps = List.of();
        private int next;
        private int busyUntil;
        private boolean hitbox;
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
        Model model = new Model(design, at, pieces, new HashMap<>(), new Clicks());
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
        require(model, name, target);
        play(model, target, animation, null);
        model.moves().put(target, animation);
    }

    void onClick(String name, List<List<Move>> steps) {
        Model model = model(name);
        steps.forEach(step -> step.forEach(move -> require(model, name, move.target())));
        Clicks clicks = model.clicks();
        clicks.steps = steps;
        clicks.next = 0;
        if (!clicks.hitbox) {
            float[] bounds = model.design().bounds();
            MotionDisplay first = model.pieces().getFirst().display();
            first.hitbox(Math.min(MotionDisplay.MAX_HITBOX_SIZE, bounds[0] * 2f), Math.min(MotionDisplay.MAX_HITBOX_SIZE, bounds[1]));
            first.onClick(click -> press(name));
            clicks.hitbox = true;
        }
    }

    // what a player click does
    String press(String name) {
        Model model = model(name);
        Clicks clicks = model.clicks();
        if (clicks.steps.isEmpty()) {
            return name + " does nothing on click yet, use onclick first";
        }
        int now = Bukkit.getCurrentTick();
        if (now < clicks.busyUntil) {
            return name + " is still moving from the last click";
        }
        int step = clicks.next++ % clicks.steps.size();
        int longest = 0;
        for (Move move : clicks.steps.get(step)) {
            Animation idle = model.moves().get(move.target());
            // after a click move the loop that was there goes on
            play(model, move.target(), move.animation(),
                    idle != null && idle.isEndless() ? () -> play(model, move.target(), idle, null) : null);
            longest = Math.max(longest, move.ticks());
        }
        clicks.busyUntil = now + longest;
        return "played step " + (step + 1) + " of " + clicks.steps.size() + ", it takes " + longest + " ticks";
    }

    private static void require(Model model, String name, String target) {
        if (target != null && model.pieces().stream().noneMatch(piece -> piece.names().contains(target))) {
            throw new IllegalArgumentException("'" + name + "' has no group or part named '" + target + "'");
        }
    }

    private static void play(Model model, String target, Animation animation, Runnable onEnd) {
        for (Piece piece : model.pieces()) {
            if (piece.display().isRemoved()) {
                continue;
            }
            if (target == null) {
                piece.display().play(animation, onEnd);
            } else if (piece.names().contains(target)) {
                piece.display().play(target, animation, onEnd);
            }
        }
    }

    // what a photo needs: the blocks around a build and everything built here, seen by the player or from the front
    Photo.Shot shot(String name, Player player, Textures textures) {
        Model model = model(name);
        Location at = model.at();
        float[] bounds = model.design().bounds();
        long time = at.getWorld().getTime();
        float light = daylight(time);
        // reading the blocks also loads the chunks, the camera search needs them
        List<Photo.Surface> surfaces = new ArrayList<>(Blocks.around(at, light, textures));
        Location middle = at.clone().add(0, bounds[1] / 2, 0);
        Location from = player != null && player.getWorld().equals(at.getWorld()) && player.getEyeLocation().distance(at) < 48
                ? player.getEyeLocation() : viewpoint(middle, bounds);
        float[] target = {(float) middle.getX(), (float) middle.getY(), (float) middle.getZ()};
        float[] eye = {(float) from.getX(), (float) from.getY(), (float) from.getZ()};
        double half = Math.max(bounds[1] * 0.65, bounds[0] * 1.3 * 9 / 16);
        float fov = (float) Math.clamp(2 * Math.toDegrees(Math.atan(half / from.distance(middle))), 40, 75);
        boolean day = light > 0.7f;
        for (Model other : models.values()) {
            if (other.at().getWorld().equals(at.getWorld())) {
                for (Preview.Quad quad : inWorld(other)) {
                    surfaces.add(new Photo.Surface(quad.corners(), null, null, quad.argb() & 0xffffff, 0f));
                }
            }
        }
        return new Photo.Shot(surfaces, eye, target, fov, day ? 0x78a7ff : 0x070a1f, day ? 0xc4dcff : 0x2a2150);
    }

    private static float daylight(long time) {
        if (time < 12000) {
            return 1f;
        }
        if (time < 13800) {
            return 1f - (time - 12000) / 1800f * 0.55f;
        }
        return time < 22200 ? 0.45f : 0.45f + (time - 22200) / 1800f * 0.55f;
    }

    // in front of the build if nothing is in the way there, else further around it or higher up
    private static Location viewpoint(Location middle, float[] bounds) {
        double away = Math.max(bounds[0], bounds[1]) * 2 + 3;
        Location best = middle;
        int most = -1;
        for (int lift : new int[]{1, 4, 8}) {
            for (int turn : new int[]{0, -30, 30, -60, 60, 180}) {
                double yaw = Math.toRadians(middle.getYaw() + turn);
                Location eye = middle.clone().add(-Math.sin(yaw) * away, lift, Math.cos(yaw) * away);
                int clear = clearRays(eye, middle, bounds, yaw);
                if (clear == 4) {
                    return eye;
                }
                if (clear > most) {
                    most = clear;
                    best = eye;
                }
            }
        }
        return best;
    }

    // how much of the build can be seen from there: its middle, top and both sides
    private static int clearRays(Location eye, Location middle, float[] bounds, double yaw) {
        if (!eye.getBlock().isPassable()) {
            return 0;
        }
        Vector side = new Vector(Math.cos(yaw), 0, Math.sin(yaw)).multiply(bounds[0] * 0.7);
        List<Vector> spots = List.of(new Vector(), new Vector(0, bounds[1] * 0.4, 0), side, side.clone().multiply(-1));
        int clear = 0;
        for (Vector spot : spots) {
            Vector to = middle.toVector().add(spot).subtract(eye.toVector());
            if (eye.getWorld().rayTraceBlocks(eye, to.clone().normalize(), to.length(), FluidCollisionMode.NEVER, true) == null) {
                clear++;
            }
        }
        return clear;
    }

    private static List<Preview.Quad> inWorld(Model model) {
        List<Preview.Quad> quads = Preview.quads(model.design(), model.moves(), 0f);
        double turn = Math.toRadians(model.at().getYaw());
        float cos = (float) Math.cos(turn);
        float sin = (float) Math.sin(turn);
        for (Preview.Quad quad : quads) {
            for (float[] corner : quad.corners()) {
                float x = corner[0];
                float z = corner[2];
                corner[0] = (float) model.at().getX() + x * cos - z * sin;
                corner[1] += (float) model.at().getY();
                corner[2] = (float) model.at().getZ() + x * sin + z * cos;
            }
        }
        return quads;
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
