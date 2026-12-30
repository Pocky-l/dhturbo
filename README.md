<p align="center">
  <img src="src/main/resources/logo.png" alt="Turbo for Distant Horizons" width="160">
</p>

<h1 align="center">Turbo for Distant Horizons</h1>

<p align="center">
  <b>Distant terrain several times faster</b> - an addon for <a href="https://www.curseforge.com/minecraft/mc-mods/distant-horizons">Distant Horizons</a> that builds distant terrain straight from the world noise, with the game's own trees and structures.
</p>

<p align="center">
  <a href="https://www.curseforge.com/minecraft/mc-mods/turbo-for-distant-horizons"><img alt="CurseForge downloads" src="https://img.shields.io/curseforge/dt/1734835?logo=curseforge&label=CurseForge&color=F16436"></a>
  <a href="https://www.minecraft.net"><img alt="Minecraft 1.20.1 to 26.3" src="https://img.shields.io/badge/Minecraft-1.20.1%20to%2026.3-62B47A"></a>
  <a href="https://neoforged.net"><img alt="NeoForge" src="https://img.shields.io/badge/Loader-NeoForge-F16436"></a>
  <a href="https://fabricmc.net"><img alt="Fabric" src="https://img.shields.io/badge/Loader-Fabric-DBD0B4"></a>
  <a href="https://files.minecraftforge.net"><img alt="Forge" src="https://img.shields.io/badge/Loader-Forge-DFA86A"></a>
  <a href="https://www.curseforge.com/minecraft/mc-mods/distant-horizons"><img alt="Requires Distant Horizons 3.3+" src="https://img.shields.io/badge/Requires-Distant%20Horizons%203.3%2B-3082D6"></a>
  <a href="LICENSE"><img alt="License MIT" src="https://img.shields.io/badge/License-MIT-blue"></a>
</p>

<p align="center">
  <a href="https://www.youtube.com/watch?v=scB_5JrGfXc"><img src="https://img.youtube.com/vi/scB_5JrGfXc/hqdefault.jpg" alt="Turbo for Distant Horizons showcase video" width="720"></a>
</p>

## Versions

| Minecraft | Loader | Source |
|---|---|---|
| 26.3 | [NeoForge](https://neoforged.net), [Fabric](https://fabricmc.net) | branch `26.3` |
| 26.2 | NeoForge, Fabric | branch `26.2` |
| 26.1.2 | NeoForge, Fabric | branch `26.1.2` |
| 1.21.11 | NeoForge, Fabric | branch `1.21.11` |
| 1.21.1 | NeoForge, Fabric | branch `main` |
| 1.20.1 | [Forge](https://files.minecraftforge.net), Fabric | branch `1.20.1` |

Every version needs [Distant Horizons](https://www.curseforge.com/minecraft/mc-mods/distant-horizons) 3.3.3 or newer (3.4
and 3.5 work too) for its Minecraft version. On Fabric it also needs [Fabric API](https://www.curseforge.com/minecraft/mc-mods/fabric-api) and
[Forge Config API Port](https://www.curseforge.com/minecraft/mc-mods/forge-config-api-port).

## Features

- 🚀 **Fast distant terrain** - level-of-detail terrain without generating chunks: a far tile costs about as much as a
  near one.
- ⚡ **Horizon first** - in singleplayer the whole view of a new world is there about 3 seconds after you join, a step or
  two coarser at first (no huge blocks up front), then it sharpens pass by pass, starting with what you look at. Every tile is done in about 20 seconds (6-core PC,
  LOD radius 256 chunks).
- 🖱️ **Smooth while it loads** - a third less processor time than 1.6.8 for the same view, and fewer long frames. After
  joining or teleporting Distant Horizons starts with fewer threads, and the generator steps back when frames, server
  ticks or memory suffer.
- 📊 **Measured** - in Distant Horizons' own pregeneration (1 km around spawn, same world): about 7x faster than its
  default chunk generation with under a fifth of the CPU time; 94-98% of land columns have the real height at every
  distance and biomes agree on 99.5%, checked against real chunks
  ([how it works](https://github.com/Pocky-l/dhturbo/blob/main/docs/how-it-works.md)). In play, Distant Horizons' own
  saving and meshing often set the pace.
- 🎯 **Exact terrain near you** - while the generator is idle, the chunks just past your render distance are redrawn by
  the game's real generator, with caves, ores on cliffs, trees and plants: in test runs 92 to 95% of columns then
  matched the real world. It waits while the server is busy or you move fast. Config `exact_radius`; dedicated servers
  opt in with `exact_radius_server`.
- 🧵 **Every core at work** - each tile is split across all worker threads, and while Distant Horizons is busy with
  its own work, idle threads prepare the structures around you before their tiles are asked for.
- 🏠 **Your world in the distance** - chunks the world has saved (builds, adventure maps, pregenerated terrain) reach
  Distant Horizons as they are, nearest first, in the background.
- 🌲 **Real trees and plants** - the game's own vegetation is replayed up to 4-block columns: trees, grass, flowers,
  sugar cane and pumpkins with its species and shapes. About 7 in 10 tree columns land on the real spot at full detail,
  over half at 4-block columns, jungles far fewer; farther away, approximate trees shaped like their species.
- 🏔️ **The world's own surface** - the game's surface rules (also those of data packs and terrain mods) cover the
  distant ground: gravel shores, calcite, powder snow, badlands bands and hoodoos, frozen ocean icebergs; snow and ice
  by temperature; cliffs show grass on top and dirt and stone on their walls, like the real ones.
- 🏘️ **Structures in the distance** - villages, pillager outposts, temples, witch huts, mansions, ocean monuments,
  shipwrecks, ocean ruins, ruined portals and the structures of mods stand where and as the game will build them, on
  the ground they flatten; in a comparison with real generation every structure was found at its real place.
- 🔥 **The Nether and the End** - caverns, the lava sea, soul sand valleys, nylium forests and basalt deltas under the
  bedrock roof, floating End islands; fortresses, bastions and end cities block for block.
- 🌋 **Lava lakes** - where and as the game places them.
- 🌼 **Grass and flowers** - distant meadows get grass and the biome's own flowers (tulip fields, flower forest
  patches where the game puts them); flowers no longer turn whole blocks red or yellow in the distance.
- 🖼️ **No vanishing terrain** while Distant Horizons swaps tiles for more detailed ones.
- 🌐 **Multiplayer** - a server without Distant Horizons shares the seed and terrain settings, so players generate the
  distance themselves; a server with it sends its own distant terrain and keeps the seed.

**Limits:** terrain already drawn stays as it was until you run `/dhturbo regenerate`, also after an update. Players
generating the distance on a server without Distant Horizons get the seed's terrain: builds show once they have been
there. Beyond `exact_radius`, underground structures (mineshafts, strongholds, ancient cities) and caves are not drawn.

## Compatibility

Terrain, biome and structure mods that work through data packs are generated like vanilla. Checked against real
generation:

[![Terralith](https://raw.githubusercontent.com/Pocky-l/dhturbo/main/docs/compat/terralith.png)](https://www.curseforge.com/minecraft/mc-mods/terralith) ✅ **[Terralith](https://www.curseforge.com/minecraft/mc-mods/terralith)** - its biomes, surface and structures in the distance (top block 94%, land heights 95% exact)

[![Tectonic](https://raw.githubusercontent.com/Pocky-l/dhturbo/main/docs/compat/tectonic.png)](https://www.curseforge.com/minecraft/mc-mods/tectonic) ✅ **[Tectonic](https://www.curseforge.com/minecraft/mc-mods/tectonic)** - its mountains and rivers in the distance; its terrain takes the generator about twice as long

[![ReTerraForged](https://raw.githubusercontent.com/Pocky-l/dhturbo/main/docs/compat/reterraforged.png)](https://www.curseforge.com/minecraft/mc-mods/reterraforged-from-the-ashes) ✅ **[ReTerraForged: From the Ashes](https://www.curseforge.com/minecraft/mc-mods/reterraforged-from-the-ashes)** - its continents, mountains and rivers in the distance (heights within 4 blocks on 99% of columns: its erosion is not drawn). In multiplayer the server draws them, players do not generate them themselves

[![FreeTerraForged](https://raw.githubusercontent.com/Pocky-l/dhturbo/main/docs/compat/freeterraforged.png)](https://modrinth.com/mod/freeterraforged) ✅ **[FreeTerraForged](https://modrinth.com/mod/freeterraforged)** - its terrain presets in the distance (Minecraft 1.21.1; heights within 4 blocks on 98% of columns: its erosion is not drawn). In multiplayer the server draws them, players do not generate them themselves

A world whose terrain the mod cannot read (a mod with its own chunk generator) is left to Distant Horizons, which draws its rough surface there: the mod checks every world against the game's generator when it loads and tells whoever runs the world in chat.

## Controls

None. The mod works on its own once installed. With F3 open, a line shows what it is doing.

`/dhturbo regenerate` (operators and the host of a world) deletes the world's distant terrain: the generator draws it
again and saved chunks are read again. Run it once after an update to get its fixes on terrain already drawn. What
Distant Horizons generated from chunks that were never saved is drawn anew by this mod.

## Crafting

The mod adds no blocks or items.

## Configuration

`config/dhturbo-common.toml`, also editable in game (Mods -> Turbo for Distant Horizons -> Config):

| Option | Default | Meaning |
|---|---|---|
| `generator` | `TURBO` | What generates distant terrain: `TURBO` this mod, `DISTANT_HORIZONS` its own generator, `NONE` nothing (you see only where you have been) |
| `threads` | `0` | Worker threads. 0 = automatic: up to two thirds of the CPU cores, fewer while the game would stutter. Another number is used as it is (needs a restart) |
| `exact_radius` | `16` | Chunks around you redrawn by the game's real generator while idle, singleplayer; a radius below your render distance does nothing; 0 = off |
| `exact_radius_server` | `0` | The same on a dedicated server with Distant Horizons, around every player online; 0 = off |
| `full_resolution` | `false` | Let caves shape columns up to 4 blocks wide everywhere; about twice the time, few columns change |
| `fake_trees` | `true` | Draw trees in distant forests; off also turns off `real_trees` |
| `real_trees` | `true` | Replay the game's tree placement on detailed terrain near the player |
| `vanilla_surface` | `true` | Cover distant ground with the world's own surface rules; off: one typical block per biome, a little faster |
| `real_chunks_nearby` | `false` | Follow the Distant Horizons generator plan: with its default plan, detailed terrain near you is drawn fast first, then replaced by real chunk generation |
| `structures` | `true` | Build the world's structures (villages, temples, shipwrecks, ...) on distant terrain; underground ones are left out |
| `ground_cover` | `true` | Grass and flowers: the game's own near you, per biome farther away |
| `soft_plant_colors` | `true` | Client: blend plant colours into the ground under them instead of painting the whole block (all LODs, also from real chunks) |
| `excluded_dimensions` | `[]` | Dimensions left to the Distant Horizons generator, by id, e.g. `["minecraft:the_end"]`. It draws its rough surface there; for real chunks turn on `real_chunks_nearby` too |
| `trust_server_terrain` | `false` | Client: on a server that shares its seed, generate distant terrain even when the terrain of your game differs from the server's; it may then look different from the real one |
| `share_worldgen` | `true` | Server without Distant Horizons: send players with this mod the world seed and terrain settings, so they generate distant terrain themselves; turn off if players must not know the seed |

By default the mod switches the Distant Horizons generator plan to "surface only" at runtime, so Distant Horizons
does not spend time regenerating terrain this mod already made; with `real_chunks_nearby` it follows your plan instead.
A plan set to "disabled", or "chunks only" with existing chunks only, is respected. Your Distant Horizons config file
is not changed. Options that change how terrain is drawn take effect the next time the world loads, on new terrain.

## Installation

1. Install [NeoForge](https://neoforged.net) or [Fabric](https://fabricmc.net), or [Forge](https://files.minecraftforge.net) on
   Minecraft 1.20.1. On Fabric add [Fabric API](https://www.curseforge.com/minecraft/mc-mods/fabric-api) and
   [Forge Config API Port](https://www.curseforge.com/minecraft/mc-mods/forge-config-api-port).
2. Install [Distant Horizons](https://www.curseforge.com/minecraft/mc-mods/distant-horizons) 3.3.3 or newer (3.4 and 3.5 work too).
3. Put the mod for your version into the `mods` folder: on the client for singleplayer; on the server and the clients for multiplayer.
   Distant Horizons is needed on the clients; on the server it is optional.

## Building

```sh
./gradlew build
```

The jar is written to `build/libs/`. `./gradlew runGameTestServer` runs the game tests; with the environment variable
`DHTURBO_BENCH=1` it also prints the generator benchmark.

## Credits

- Author: **Pocky**.
- Built on the [Distant Horizons](https://www.curseforge.com/minecraft/mc-mods/distant-horizons) API by James Seibel
  and the Distant Horizons team.
- The logo is the Distant Horizons icon by the Distant Horizons team with a lightning bolt added.

<!-- more-mods:start -->
## More mods by Pocky

**🌦️ Weather & nature**

<table>
  <tr>
    <td width="56"><a href="https://www.curseforge.com/minecraft/mc-mods/hoarfrost-snow-blizzards"><img src="docs/more-mods/hoarfrost.png" width="48" alt="Hoarfrost: Snow & Blizzards"></a></td>
    <td><a href="https://www.curseforge.com/minecraft/mc-mods/hoarfrost-snow-blizzards"><b>Hoarfrost: Snow & Blizzards</b></a> - seven kinds of snowfall, a living wind and soft snow on the land (<a href="https://github.com/Pocky-l/hoarfrost">source</a>)</td>
  </tr>
  <tr>
    <td width="56"><a href="https://www.curseforge.com/minecraft/mc-mods/petrichor-rain-storms"><img src="docs/more-mods/petrichor.png" width="48" alt="Petrichor: Rain & Storms"></a></td>
    <td><a href="https://www.curseforge.com/minecraft/mc-mods/petrichor-rain-storms"><b>Petrichor: Rain & Storms</b></a> - realistic rain, puddles, drips and branching lightning (<a href="https://github.com/Pocky-l/petrichor">source</a>)</td>
  </tr>
  <tr>
    <td width="56"><a href="https://www.curseforge.com/minecraft/mc-mods/rustling-leaves"><img src="docs/more-mods/rustling_leaves.png" width="48" alt="Rustling Leaves"></a></td>
    <td><a href="https://www.curseforge.com/minecraft/mc-mods/rustling-leaves"><b>Rustling Leaves</b></a> - falling leaves and leaf piles you can wade through and rake, client-side (<a href="https://github.com/Pocky-l/rustling-leaves">source</a>)</td>
  </tr>
</table>

**🎨 Graphics & performance**

<table>
  <tr>
    <td width="56"><a href="https://www.curseforge.com/minecraft/shaders/pocky-shaders"><img src="docs/more-mods/pocky_shaders.png" width="48" alt="Pocky Shaders"></a></td>
    <td><a href="https://www.curseforge.com/minecraft/shaders/pocky-shaders"><b>Pocky Shaders</b></a> - a cosy, natural shader pack that shows the weather of these mods (<a href="https://github.com/Pocky-l/pocky-shaders">source</a>)</td>
  </tr>
</table>

**🎄 Decoration**

<table>
  <tr>
    <td width="56"><a href="https://www.curseforge.com/minecraft/mc-mods/deck-the-fir"><img src="docs/more-mods/deck_the_fir.png" width="48" alt="Deck the Fir"></a></td>
    <td><a href="https://www.curseforge.com/minecraft/mc-mods/deck-the-fir"><b>Deck the Fir</b></a> - a Christmas tree to decorate by hand with any item, lights and garlands (<a href="https://github.com/Pocky-l/deck-the-fir">source</a>)</td>
  </tr>
</table>

**🔮 Magic**

<table>
  <tr>
    <td width="56"><a href="https://www.curseforge.com/minecraft/mc-mods/hextale"><img src="docs/more-mods/hextale.png" width="48" alt="HexTale"></a></td>
    <td><a href="https://www.curseforge.com/minecraft/mc-mods/hextale"><b>HexTale</b></a> - hextech magic to research, distil and bind with runes, inspired by Arcane and Thaumcraft (<a href="https://github.com/Pocky-l/HexTale">source</a>)</td>
  </tr>
</table>

**⚡ Tech & energy**

<table>
  <tr>
    <td width="56"><a href="https://www.curseforge.com/minecraft/mc-mods/mekanism-advancedgenerators"><img src="docs/more-mods/mekanismadvancedgenerators.png" width="48" alt="Mekanism Advanced Generators"></a></td>
    <td><a href="https://www.curseforge.com/minecraft/mc-mods/mekanism-advancedgenerators"><b>Mekanism Advanced Generators</b></a> - nine tiers of solar panels, big solar generators, cubes and cables for Mekanism (<a href="https://github.com/Pocky-l/Mekanism-MoreSolarPanels">source</a>)</td>
  </tr>
</table>

**🛠️ Server tools**

<table>
  <tr>
    <td width="56"><a href="https://www.curseforge.com/minecraft/mc-mods/inventory-backups"><img src="docs/more-mods/inventorybackups.png" width="48" alt="Inventory Backups"></a></td>
    <td><a href="https://www.curseforge.com/minecraft/mc-mods/inventory-backups"><b>Inventory Backups</b></a> - inventory and ender chest backups with one-click restore for admins (<a href="https://github.com/Pocky-l/inventory-backups">source</a>)</td>
  </tr>
</table>

**🧩 Libraries & addons**

<table>
  <tr>
    <td width="56"><a href="https://www.curseforge.com/minecraft/mc-mods/diegesis"><img src="docs/more-mods/diegesis.png" width="48" alt="Diegesis"></a></td>
    <td><a href="https://www.curseforge.com/minecraft/mc-mods/diegesis"><b>Diegesis</b></a> - a library for interfaces you work with right on the block, with no menu screen (<a href="https://github.com/Pocky-l/diegesis">source</a>)</td>
  </tr>
  <tr>
    <td width="56"><a href="https://www.curseforge.com/minecraft/mc-mods/hands-on-cobblemon"><img src="docs/more-mods/handson_cobblemon.png" width="48" alt="Hands-On Cobblemon"></a></td>
    <td><a href="https://www.curseforge.com/minecraft/mc-mods/hands-on-cobblemon"><b>Hands-On Cobblemon</b></a> - hold the Pokedex, pet your Pokemon and work Cobblemon's machines with your own hands (<a href="https://github.com/Pocky-l/handson-cobblemon">source</a>)</td>
  </tr>
  <tr>
    <td width="56"><a href="https://www.curseforge.com/minecraft/mc-mods/hands-on-delight"><img src="docs/more-mods/handson_delight.png" width="48" alt="Hands-On Delight"></a></td>
    <td><a href="https://www.curseforge.com/minecraft/mc-mods/hands-on-delight"><b>Hands-On Delight</b></a> - cook in Farmer's Delight with your own hands, right on its blocks (<a href="https://github.com/Pocky-l/handson-delight">source</a>)</td>
  </tr>
  <tr>
    <td width="56"><a href="https://www.curseforge.com/minecraft/mc-mods/hands-on-fishing"><img src="docs/more-mods/handson_fishing.png" width="48" alt="Hands-On Fishing"></a></td>
    <td><a href="https://www.curseforge.com/minecraft/mc-mods/hands-on-fishing"><b>Hands-On Fishing</b></a> - build your fishing rod by hand and reel in live fish, alone or with other fishing mods (<a href="https://github.com/Pocky-l/handson-fishing">source</a>)</td>
  </tr>
  <tr>
    <td width="56"><a href="https://www.curseforge.com/minecraft/mc-mods/hands-on-furniture"><img src="docs/more-mods/handson_furniture.png" width="48" alt="Hands-On Furniture"></a></td>
    <td><a href="https://www.curseforge.com/minecraft/mc-mods/hands-on-furniture"><b>Hands-On Furniture</b></a> - open MrCrayfish's fridges, cabinets and drawers by hand and put food anywhere on their shelves (<a href="https://github.com/Pocky-l/handson-furniture">source</a>)</td>
  </tr>
  <tr>
    <td width="56"><a href="https://www.curseforge.com/minecraft/mc-mods/hands-on-lets-do"><img src="docs/more-mods/handson_letsdo.png" width="48" alt="Hands-On Let's Do"></a></td>
    <td><a href="https://www.curseforge.com/minecraft/mc-mods/hands-on-lets-do"><b>Hands-On Let's Do</b></a> - work at the Let's Do stations with your own hands, right where they stand (<a href="https://github.com/Pocky-l/handson-letsdo">source</a>)</td>
  </tr>
  <tr>
    <td width="56"><a href="https://www.curseforge.com/minecraft/mc-mods/hands-on-vanilla"><img src="docs/more-mods/handson_vanilla.png" width="48" alt="Hands-On Vanilla"></a></td>
    <td><a href="https://www.curseforge.com/minecraft/mc-mods/hands-on-vanilla"><b>Hands-On Vanilla</b></a> - craft and smelt with your own hands, right on the crafting table and the furnace, client-side (<a href="https://github.com/Pocky-l/handson-vanilla">source</a>)</td>
  </tr>
</table>

<!-- more-mods:end -->

## License

[MIT](LICENSE)
