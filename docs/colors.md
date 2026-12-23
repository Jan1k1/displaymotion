# Flat colors

You can build with plain colored squares. No vanilla textures, no resource pack, any color you want. `face` and `box` come with 0.7.0, until then build from source with `./gradlew build`.

The trick is vanilla: a text display whose text is one space shows only its background. `face` turns that background into an exact 1 by 1 square.

## A face

```java
MotionDisplay sign = motion.model(location)
        .face("red", Color.RED, Pose.IDENTITY.withOffset(0f, 1f, 0f).withScale(2f, 1f, 1f))
        .spawn()
        .brightness(new Display.Brightness(15, 15));
```

- The scale is the size in blocks. This face is 2 wide and 1 tall.
- The offset is the center.
- It faces +Z and you can only see it from the front. Turn it with `withRotation`. For two sides use two faces, one with yaw 180.
- `Color.fromARGB(...)` with a low alpha gives a see through face.

`Color` is `org.bukkit.Color`.

## A box

A box is six faces with one name.

```java
MotionDisplay robot = motion.model(location)
        .box("body", Color.fromRGB(0x3498db), Pose.IDENTITY.withOffset(0f, 1f, 0f).withScale(0.8f, 1f, 0.5f))
        .box("head", Color.fromRGB(0xecf0f1), Pose.IDENTITY.withOffset(0f, 0.75f, 0f).withScale(0.5f), "body")
        .spawn()
        .brightness(new Display.Brightness(15, 15));
```

- The pose scale is the size of the box.
- The sides get a bit darker than the top, so you can see the shape.
- The name is a group. `display.play("head", animation)` moves the whole head, and `head` moves with `body`.

## Light

Faces are lit by the world, like blocks. At night they are dark. Set full brightness, like in the examples, to get the exact color.

## Change a color

```java
display.background("head.front", Color.YELLOW);
```

The six faces of a box are named `.front`, `.back`, `.right`, `.left`, `.top` and `.bottom`. `display.background(color)` without a name only changes text parts, faces keep their color.

## Limits

- A face is 1 part and a box is 7. A model holds 256 parts, so 36 boxes. Use more models for more.
- Each face is one more entity for the player's game to draw. Use one big face where you can.
- Two faces in the same plane flicker. Move the one on top 0.01 forward.
