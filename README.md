# Monarch Cape

A huge, physics-driven royal cape for **Minecraft 26.3 (Fabric)**. It fans out more than 9 blocks wide while you fly, trails over 8 blocks behind you on the ground, and drapes over the terrain instead of cutting through it.

Client-side only: it works in singleplayer and on any server, and only you can see it.

> **Beta.** Expect rough edges, and please report them.

---

## Features

- **Moves like heavy cloth**
  - *In the air:* opens into a wide fan with waves travelling from the shoulders to the hem, and follows your turns, climbs, dives and free falls.
  - *On the ground:* an 8.4-block train follows the path you walked. Turn on the spot and it stays where it lies while the cloth gathers around you.
- **Collides with the world and with you**
  - Folds over steps and ledges, and stops at walls.
  - Follows your real pose, including swinging arms and legs, crouching and armor.
- **Live control panel** (`K`)
  - Opens beside the game without pausing it, so you can watch changes in third person.
  - Wind direction (relative to you or to the world), wind strength, wave height, wave count and speed, cape width and length.
- **Colors and textures**
  - Color picker for the whole cape, or for the outer and inner side separately.
  - Drag and drop a `.png` onto the game window to use it as a texture. Transparent pixels are cut out, for torn hems.
- **Poses** (`V` to toggle)
  - Arms outstretched, arms crossed, hands behind back, hands on hips, arms raised. Off by default.
- **English and Vietnamese**, following the game's language setting.

## Controls

| Key | Action |
| :--- | :--- |
| `K` | Open the cape studio (wind, colors and textures, poses) |
| `V` | Turn the selected pose on or off |

Both keys can be changed in Minecraft's controls menu. If [Mod Menu](https://modrinth.com/mod/modmenu) is installed, the studio also opens from there.

## Installation

1. Install [Fabric Loader](https://fabricmc.net/use/) for Minecraft 26.3.
2. Put [Fabric API](https://modrinth.com/mod/fabric-api) and this mod's `.jar` in your `mods` folder.

## Configuration

Settings are saved in `config/monarch-cape-v6.json`. These options are only available there:

| Option | Default | Meaning |
| :--- | :--- | :--- |
| `renderOnOtherPlayers` | `false` | Also draw your cape design on other players (only on your screen) |
| `hideVanillaCape` | `true` | Hide the regular cape while this one is shown |
| `pleatDepth` | `0.1` | Depth of the vertical folds |

Your own textures go in `config/monarch-cape/textures/`. The mod creates three samples there.

## Known limitations

- Layers of the cape can pass through each other when you spin or turn suddenly, especially on rough ground.
- The cape can crumple, or a block can poke through it, when you pass close by a thin wall or pillar.
- Held items can poke through the cape.

---

## Building from source

Requires **JDK 25**.

```bash
# Windows
.\gradlew.bat build

# Linux / macOS
./gradlew build
```

The `.jar` ends up in `build/libs/`. The version is set in `gradle.properties`.

## Use of AI

AI agents helped with parts of this project:

- Building the tools used to test the cape and wind physics
- Finding and fixing bugs
- Cleaning up the code

## License

[MIT](LICENSE)
