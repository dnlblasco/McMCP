<div align="center">

# McMCP

**Control your Minecraft client over [MCP](https://modelcontextprotocol.io)**

![Minecraft](https://img.shields.io/badge/Minecraft-1.8_to_26.4-62B47A?style=for-the-badge)
![Loaders](https://img.shields.io/badge/Loaders-Fabric_%7C_NeoForge_%7C_Forge-DBD0B4?style=for-the-badge)
![Kotlin](https://img.shields.io/badge/Kotlin-2.5-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)
![Status](https://img.shields.io/badge/Status-WIP-yellow?style=for-the-badge)
[![Release](https://img.shields.io/github/v/release/dnlblasco/McMCP?style=for-the-badge)](https://github.com/dnlblasco/McMCP/releases/latest)
[![License](https://img.shields.io/badge/License-MIT-blue?style=for-the-badge)](LICENSE)

</div>

## Features

- 🌐 Connect to servers
- 📸 Take screenshots and 360° panoramas
- 📜 Read logs and chat
- 🏃 Move, look and click
- 🗺️ Pathfinding, block search and terrain maps
- ⌨️ Run commands
- 🖱️ Interact with the UI
- ⚙️ Change settings
- 🏰 Large builds, from a lighthouse to a village

> [!WARNING]
> Early development. Automating the client may get you banned on servers with anticheat.

## Installation

Download one file from the [latest release](https://github.com/dnlblasco/McMCP/releases/latest) (under Assets), put it in your `mods` folder and start the game. Each file works on every version in its row.

| Loader | Minecraft | File | Also needs |
| --- | --- | --- | --- |
| [Fabric](https://fabricmc.net/use/) | 1.14 to 26.4 | `mcmcp-fabric-<version>.jar` | [Fabric API](https://modrinth.com/mod/fabric-api) (not needed on 1.14) and [Fabric Language Kotlin](https://modrinth.com/mod/fabric-language-kotlin) |
| [NeoForge](https://neoforged.net/) | 1.20.1 to 26.4 | `mcmcp-neoforge-<version>.jar` | Nothing |
| [Forge](https://files.minecraftforge.net/) | 1.17.1 to 26.4 | `mcmcp-forge-1.17.1-26.4-<version>.jar` | Nothing |
| | 1.13.2 to 1.16.5 | `mcmcp-forge-1.13.2-1.16.5-<version>.jar` | Nothing |
| | 1.8 to 1.12.2 | `mcmcp-forge-1.8-1.12.2-<version>.jar` | Nothing |

<details>
<summary>Build from source</summary>

Needs a JDK. Each loader has its own directory, and code shared by all of them is in `common`. For Fabric on 26.4 the jar ends up in `fabric/modern/build/libs`.

```sh
git clone https://github.com/dnlblasco/McMCP.git
cd McMCP
./gradlew -p fabric/modern build
```

</details>

## Connect

Start the game, then add McMCP to your agent.

**Claude Code**

```sh
claude mcp add --transport http --scope user minecraft http://127.0.0.1:25599/mcp
```

**Codex**

```sh
codex mcp add minecraft --url http://127.0.0.1:25599/mcp
```

**Antigravity CLI (agy)**

```sh
agy mcp add minecraft http://127.0.0.1:25599/mcp
```

**Gemini CLI**

```sh
gemini mcp add --transport http --scope user minecraft http://127.0.0.1:25599/mcp
```

**VS Code**

```sh
code --add-mcp '{"name":"minecraft","type":"http","url":"http://127.0.0.1:25599/mcp"}'
```

**OpenCode**, in `~/.config/opencode/opencode.json`:

```json
{
  "mcp": {
    "minecraft": { "type": "remote", "url": "http://127.0.0.1:25599/mcp", "enabled": true }
  }
}
```

**Cursor**, in `~/.cursor/mcp.json`:

```json
{
  "mcpServers": {
    "minecraft": { "url": "http://127.0.0.1:25599/mcp" }
  }
}
```

Any other client works too: add a Streamable HTTP server with the URL `http://127.0.0.1:25599/mcp`.

## Configuration

Open **Options > McMCP...** in game, or edit `config/mcmcp.toml`:

- **Port** of the server, which only listens on `127.0.0.1`.
- **Token**, off by default. If you require it, clients must send `Authorization: Bearer <token>`.
- **Permissions**: switch off movement, menus, chat, commands, joining worlds, changing settings or building, or go read-only.
- **Tools** can also be switched off one by one.

Press **F10** at any time to take back control.

## Scripts

The model can write Lua to do many things in one call, and save scripts to reuse them later. Every tool is a function on `mc`:

```lua
-- Walks a square of args.size blocks.
local p = mc.player_get().position
local x, z = math.floor(p.x), math.floor(p.z)
for _, d in ipairs({ {1, 0}, {1, 1}, {0, 1}, {0, 0} }) do
  mc.go_to({ x = x + d[1] * args.size, z = z + d[2] * args.size })
end
```

Scripts are sandboxed (no files, network or Java), follow the same permissions as the tools, and stop with the panic key. They live in `config/mcmcp/scripts` and can be switched off in Options > McMCP.

## Building

Ask for what you want: *"build me a small viking village near here"*. The model plans it, writes it as a Lua script, flies the camera around to review it and fixes what it does not like.

- You need to be in **creative**, with cheats enabled in singleplayer or operator on a server (blocks are placed there with `/fill` and `/setblock`).
- Every edit can be undone, and there are checkpoints to go back to.
- Existing builds can be protected, and chests and signs are left alone by default.
- Regions can be saved as `.schem` files and built again later. They live in `config/mcmcp/schematics`.

While the game is being controlled you will see it in the top left corner and your mouse is free.

## License

[MIT](LICENSE)
