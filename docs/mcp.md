# Build with Claude

`DisplayMotionMCP` is a small plugin that lets Claude build and animate models in your running server. You say what you want, it builds it, you see it in game.

It speaks MCP, the standard way to give an AI a set of tools, so other MCP clients that use HTTP work too.

## Setup

You need a Paper 1.21.4 or newer server and [Claude Code](https://claude.com/claude-code) on the same computer. Use a test server. Folia is not supported.

1. Download `DisplayMotionMCP-<version>.jar` from the [releases](https://github.com/Jan1k1/displaymotion/releases/latest), put it in `plugins/` and start the server. It is the only jar you need, the library and PacketEvents are inside.
2. Open `plugins/DisplayMotionMCP/connect.txt` and run the command in it in a terminal. It looks like this:

```
claude mcp add --scope user --transport http displaymotion http://127.0.0.1:25599/mcp --header "Authorization: Bearer <token>"
```

3. Join the server, start `claude` and ask: *Build a robot in front of me and make it wave.*

New models grow from the ground up, so you can watch them being made.

## If it does not work

| What you see | Fix |
| --- | --- |
| `could not start the MCP server` in the server log | Another program uses the port. Change `port` in `plugins/DisplayMotionMCP/config.yml`, restart, then run the new command from `connect.txt`. |
| Claude has no `displaymotion` tools | Start `claude` again after you add it. `claude mcp list` shows if it connects, the server has to be running. |
| It does not connect after you changed the port or the token | `claude mcp remove displaymotion`, then run the command from `connect.txt` again. |

## What the AI can do

| Tool | What |
| --- | --- |
| `guide` | Reads how to build. |
| `status` | Sees the players and the models. |
| `build` | Spawns a model and gets a picture of it back. |
| `animate` | Plays keyframes on a model, a group or a part. |
| `preview` | A picture from the front, back, side or top, also of an animation at a moment. |
| `onclick` | Makes a model do something when a player clicks it. |
| `click` | Tests a click. |
| `photo` | A 1280x720 picture of a build and the blocks around it, right in your AI chat. Nobody has to be online. |
| `remove` | Removes models. |

The AI cannot see your screen. The plugin draws the pictures from the same parts, so the AI can check its own work.

## Safety

- It only listens on `127.0.0.1`, so Claude runs on the same computer as the server. For a server somewhere else use an SSH tunnel: `ssh -L 25599:127.0.0.1:25599 you@yourserver`.
- Every request needs the token from `config.yml`. Keep `config.yml` and `connect.txt` private.
- The tools only make display entities with packets. They cannot run commands, change blocks or read your files.

## Keeping what you made

Models are gone after a restart. The request that made each one is saved in `plugins/DisplayMotionMCP/builds/<name>.json`. You can ask Claude to build it again from that file, or to turn it into Java code for your plugin.

## Write plugins with Claude

For code instead of live building, give Claude [`llms.txt`](../llms.txt), or copy the [`skills/displaymotion`](../skills/displaymotion) folder into `.claude/skills/` in your plugin project.

## Photos with real textures

The plugin draws the photo itself. A server has no screen, so this is not a screenshot: there are no mobs or players in it.
For real block textures, copy a Minecraft client jar from your PC (`.minecraft/versions/x/x.jar`, on Windows
`%APPDATA%\.minecraft\versions\x\x.jar`) into
`plugins/DisplayMotionMCP/textures/` on the server. The newest jar or zip in that folder is used.
The plugin does not ship or download Mojang's textures. Without a jar the blocks are flat colors.
