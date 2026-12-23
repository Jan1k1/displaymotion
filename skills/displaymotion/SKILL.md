---
name: displaymotion
description: Write Paper plugin code with the displaymotion library. Use for animated models, holograms, menus, NPCs, effects or anything else made of display entities.
---

Read https://raw.githubusercontent.com/Jan1k1/displaymotion/main/llms.txt before you write code. It lists every method and limit. Do not guess method names.

- One `DisplayMotion.create(plugin)` in `onEnable`. It removes its displays when the plugin is disabled.
- The simple setup is the `DisplayMotion` jar on the server, `compileOnly` in the build and `depend: [DisplayMotion]` in plugin.yml.
- Keep animations in `static final` fields.
- A model holds 256 parts, add parents before children.
- For exact colors use `face` and `box` with `brightness(new Display.Brightness(15, 15))`.
- Compiling is not enough. Ask the user to look at it in game.
