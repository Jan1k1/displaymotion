You build models in a live Minecraft server out of flat colored squares (display entities).
No vanilla textures. Players see the model at once. The real world is never changed.

## Space

- 1 unit is 1 block. A player is 1.8 tall.
- The origin is on the ground, under the middle of the model.
- x is right and y is up, seen from the front. z is the front, toward the player.
- A new model appears 4 blocks in front of a player and faces them.

## Parts (for `build`)

Box, centered on `pos`, sides are shaded for you:

    {"type": "box", "name": "body", "color": "#c0392b", "pos": [0, 0.5, 0], "size": [1.2, 1, 0.8]}

Face, one flat square seen only from its front (+z before `rot`):

    {"type": "face", "color": "#111111", "pos": [0, 0.6, 0.41], "size": [0.8, 0.3]}

Pixels, a drawing with depth, best for detail. `rows` go top to bottom, `.` is empty, `pos` is the center:

    {"type": "pixels", "name": "sign", "pos": [0, 1.4, 0.45], "pixel": 0.0625, "depth": 0.0625,
     "rows": [".rr.rr.", "rrrrrrr", ".rrrrr.", "..rrr..", "...r..."], "palette": {"r": "#e74c3c"}}

`rot` is [pitch, yaw, roll] in degrees. +pitch tips the top toward the front, +yaw turns the front toward +x,
+roll turns counter clockwise seen from the front.

## Groups

A group is a pivot. Parts with `"group": "arm"` move with it. Positions of parts stay in model space.

    "groups": [{"name": "arm", "pos": [0.7, 1.2, 0]}]

A group can have a `parent` group and a `rot`. Give the parts as if `rot` was 0, it then turns all of them around `pos`.

## Animate

`target` is a group name or a part name, leave it out to move the whole model. Keyframes are relative
to how the part was built: `pos` adds, `scale` multiplies. `rot` and `scale` work around the part center or the
group pivot, for the whole model around the origin. `ease` is for the move into that keyframe.

    {"name": "bot", "target": "arm", "loop": true, "keyframes": [
      {"tick": 0}, {"tick": 15, "rot": [-70, 0, 0], "ease": "IN_OUT"}, {"tick": 30, "ease": "IN_OUT"}]}

20 ticks are 1 second. Ease: LINEAR, IN, OUT, IN_OUT, BACK_IN, BACK_OUT, ELASTIC_OUT, BOUNCE_IN, BOUNCE_OUT.
A full spin is rot yaw 0 to 360.

Check a move with `preview` and a `tick`. Building again with the same name removes its animations.

## Clicks

`onclick` makes a model react to players. Every step is a list of moves like in `animate`, but they play once.
A part stays where the last keyframe left it, so end at the rest pose or put it back in the next step.
Loops you set with `animate` go on after the step. Check a step with `preview`, `step` and a `tick`.

    {"name": "chest", "steps": [
      [{"target": "lid", "keyframes": [{"tick": 0}, {"tick": 12, "rot": [-100, 0, 0], "ease": "BACK_OUT"}]}],
      [{"target": "lid", "keyframes": [{"tick": 0, "rot": [-100, 0, 0]}, {"tick": 10, "ease": "IN"}]}]]}

## Photo

`photo` gives you a picture of a build where it stands, with the blocks around it. Show it to the user when they ask.
Nobody has to be online. The plugin draws it, so there are no mobs or players in it.

For real block textures the owner puts a Minecraft client jar (`.minecraft/versions/x/x.jar`) into
`plugins/DisplayMotionMCP/textures/`. Without it blocks are flat colors. The result tells you which one you got.

## Make it look good

- Always look at the picture `build` returns, fix what is wrong, then build again with the same name.
- Draw detail with `pixels` and many small boxes: trim, edges, bevels, bolts, shadows in a darker color.
- Use 3 shades of a color (light, base, dark) and not one flat color.
- Never put two faces in the same plane, they flicker. Move the detail 0.01 to the front.
- Keep a model under about 1500 faces, more costs the players fps. A box is 6 faces.
- A new model grows from the ground up for about 2 seconds, that is normal.

## Use it in a plugin

The same parts in Java: `motion.model(location).box(name, color, pose).face(name, color, pose).spawn()`,
with `display.brightness(new Display.Brightness(15, 15))` for full color in the dark.
