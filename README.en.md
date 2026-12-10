# Multiverse (Fabric)

Source code and issues: https://github.com/S0uflaki/multiverse-fabric · License: MIT

🇩🇪 [Deutsche Version](README.md)

Create, load and switch between multiple worlds (dimensions) at runtime – like the Bukkit plugin *Multiverse-Core*, but as a
Fabric mod. Minecraft 26.3, Java 25.

## Concept

A **world** is a set of up to three dimensions: `<name>` (overworld), `<name>_nether` and `<name>_the_end`. They share the
seed and are linked by portals: nether portals lead to the nether of the same world, end portals to the end of the same world
(and from there back to its overworld). The vanilla dimensions form the pseudo world `vanilla`.

Worlds belong to **groups**. Worlds in the same group share player state; it is separated between groups. Separated aspects:
`inventory` (including armor), `enderchest`, `xp`, `health` (health, hunger, effects), `advancements`, `recipes` (recipe book),
`moddata` (data other mods store on the player: extra slots, backpacks, Fabric attachments),
`stats` (statistics), `spawn` (bed/respawn point) and optionally `gamemode`. By default every world has its own group (name =
world name); `vanilla` is a group. Players who die in a Multiverse group without a valid spawn point respawn in the overworld of
their world.

## Commands

All commands follow the pattern `/mv <area> <action> ...` with the areas `world`, `group`, `portal` and `config`. They need op level
gamemaster; the exception is `/mv tp` (see permissions below). `/mv help [area]` shows this overview in the game.

**Worlds (`/mv world ...`)**

| Command | Effect |
| --- | --- |
| `/mv world create <name> [normal\|nether\|end\|flat\|void] [seed] [all\|solo]` | Create a world. `normal` gets nether and end by default (`all`), the other types only one dimension (`solo`). |
| `/mv world list` | All worlds with group, seed and status |
| `/mv world info [name]` | Details of a world (group, seed, dimensions, spawn, difficulty, PvP, hardcore, status); without a name the current world |
| `/mv world tp <dimension> [player]` (short form `/mv tp`) | Teleport: `overworld`, `nether`, `end` or any dimension of a world, e.g. `adventure`, `adventure_nether` |
| `/mv world load <world>`, `/mv world unload <world>` | Load a world again / take it out of memory. Unloaded worlds keep all their data, stay in the list (`[UNLOADED]`) and stay unloaded after a restart. Players inside are moved to the vanilla world. |
| `/mv world delete <name> [purge]` | Unload and remove a world (all dimensions); with `purge` also delete its data. Asks first: confirm with `/mv confirm` (within 30 seconds). |
| `/mv world rename <world> <new>` | Rename a world (see below) |
| `/mv world clone <world> <new>` | Copy a world (dimensions, spawn, game rules, time; own group, without portals and player data) |
| `/mv world reset <world> [seed\|random]` | Regenerate a world (with confirmation): terrain, buildings and entities are deleted; settings, portals, groups and player data are kept. Without a seed you get the same terrain, with `random` or a seed new terrain |
| `/mv back` | Go back to the position before the last teleport (command, portal, travel point). Using it again switches between the two places. The place of death is not remembered. The position survives restarts |
| `/mv config worldtitle [true\|false]` | Show the world name briefly above the hotbar when switching worlds (default off) |
| `/mv version` | Shows the version of the mod and of Minecraft |
| `/mv menu` | Window with one button per world you may enter (ops additionally get Nether and End); a click teleports you (also for players without op rights) |
| `/mv world import [source] [name] [players] [hardcore] [seed=<number>]` | Import a save; without arguments a dialog window opens (see below) |
| `/mv world set <world> access default\|everyone\|op\|players` | Who may enter the world via `/mv tp`, the menu and `/mv back`: `default` (ops or permission node `multiverse:tp/<world>`), `everyone`, `op`, `players` (ops and the list from `player add\|remove <player>`) |
| `/mv world set <world> spawnprotection [radius\|off]` | Radius around the world spawn in which only ops may place and break blocks (does not cover explosions, liquids and pistons) |
| `/mv world set <world> border [size\|off]` | World border for all dimensions of the world: Overworld and End around the spawn, the Nether one eighth (vanilla scale); without a value it shows the current one. The normal `/worldborder` also only affects the world you are in |
| `/mv world set <world> difficulty <peaceful\|easy\|normal\|hard\|none>` | Difficulty of the world (overrides the group) |
| `/mv world set <world> pvp <true\|false>` | PvP (player versus player) of the world; it is the game rule `pvp` |
| `/mv world set <world> hardcore <true\|false>` | Turn hardcore on/off for the world (see below) |
| `/mv world set <world> spawn reset` | Search a new world spawn. Set it manually with `/setworldspawn` inside the world. |
| `/mv world dead <world>`, `/mv world revive <world> <player>` | Show dead players of a hardcore world / revive one |

**Groups (`/mv group ...`)**

| Command | Effect |
| --- | --- |
| `/mv group list`, `/mv group info <group>` | Groups and their worlds |
| `/mv group add <group> <world>` | Move a world into a group (`vanilla` is the vanilla world) |
| `/mv group remove <world>` | Put a world back into its own group |
| `/mv group rename <group> <new>` | Rename a group (player data, game mode and difficulty move along) |
| `/mv group set <group> gamemode <survival\|creative\|adventure\|spectator\|none>` | Fixed game mode: set once when entering the group, an op can change it freely afterwards. When leaving, the game mode of the target group or the server default applies. |
| `/mv group set <group> difficulty <peaceful\|easy\|normal\|hard\|none>` | Difficulty for all Multiverse worlds of a group |

**Portals (`/mv portal ...`)**

| Command | Effect |
| --- | --- |
| `/mv wand` | Gives the Multiverse Wand (wooden axe): left-click a block = position 1, right-click = position 2; also used for travel points |
| `/mv portal select pos1\|pos2` | Select an area by your own block position (without the wand) |
| `/mv portal create <name> <target> [color]` | Create a portal from the selection; target like `/mv tp`; color e.g. `cyan` (default), `purple`, `red` ... |
| `/mv portal list`, `info <name>`, `delete <name>`, `tp <name>` | List portals, details (target, access, permission node), remove, teleport to one |
| `/mv portal set <name> target <world> [x y z]` | Change the target: world spawn or exact coordinates |
| `/mv portal set <name> color <color>`, `name <new>`, `area`, `access <everyone\|op\|players>` | Change color, name, area (from the current selection) or access |
| `/mv portal link <a> <b> [oneway]` | Link two portals (both directions, with `oneway` only a → b) |
| `/mv portal player <name> add\|remove <player>` | Allow/remove players for the access level `players` |

**General**

| Command | Effect |
| --- | --- |
| `/mv config language [auto\|de\|en]` | Show/set the message language (see below) |
| `/mv config isolate [aspect] [true\|false]` | Choose what is separated between groups (default: everything except `gamemode`) |
| `/mv confirm` | Confirm a pending question |
| `/mv help [area]` | Help: areas `world`, `group`, `portal`, `config`; normal players only see what they may use |

**Permissions for `/mv tp`:** All other commands need op level gamemaster. Normal players can use `/mv tp <world>` for themselves
if a permissions plugin (e.g. LuckPerms) gives them a permission node: `multiverse:tp` (all worlds) or `multiverse:tp/<dimension>`
(one dimension, e.g. `multiverse:tp/adventure`). An explicit denial on the world node takes precedence. Only ops may teleport
other players.

`/multiverse` is an alias for `/mv`. Worlds are stored in `<world>/multiverse/worlds.json`, groups in `groups.json`, player
states in `players/<group>/`. Chunk data lives in `<world>/dimensions/multiverse/<name>`.

Difficulty: world before group before server setting (`/difficulty`). The vanilla dimensions always keep the server difficulty.
Hardcore worlds stay `hard`.

## Importing a save

Put the save folder into the `import/` folder in the server directory (the mod creates it on startup) or right next to the world
folder. Then there are two ways:

**Dialog window:** `/mv world import` without arguments opens a window with a list of the saves found, a name field and a checkbox
for player data. It is shown server-side, players do not need the mod.

**Command:**

```
/mv world import my_save adventure players
```

The mod copies overworld, nether and end into the new world, reads the **seed** from the save (otherwise give `seed=<number>`) and
with `players` imports the player data (inventory, advancements, statistics, recipes, spawn) into the group of the new world.
Copying runs in the background. Paths containing `/` must be quoted and must lie inside the server directory.

World settings from `level.dat` (spawn, game rules, time, weather) are not imported: the new world gets game rules and time from
the vanilla world, set the spawn with `/setworldspawn`. Player data only fits players with the same UUID. Old saves (before 26.x)
are recognized in the old folder layout, but that is untested.

**Zip file, download link, Paper server:** The source can also be a zip file in the server directory or a link to a zip file
(`/mv world import "https://example.com/world.zip" adventure players`). The mod downloads and unpacks it in the background
(limits: 4 GB download, 8 GB unpacked) and finds the save inside. A Paper/Spigot folder with `world`, `world_nether` and
`world_the_end` is recognized too.

## Unloading empty worlds automatically

So that many worlds do not cost memory while idle, **empty worlds are unloaded after 5 minutes**
(`/mv config autounload <minutes>`, `0` = off). Entering one with `/mv tp`, a portal or a travel point **loads it
automatically** (`/mv config autoload false` turns that off). A world where a player was last seen stays loaded so they
can log in there again.

## Temporary worlds (minigames, events)

`/mv world temp create [name] [type] [seed]` creates a world with its own group that is **deleted when the server stops**.
Whoever enters it from a normal world has their origin remembered: `/mv world temp leave [players]`, `/mv world temp delete <name>`
and the cleanup on restart send them back there with their inventory (the inventory stays in its own group anyway).

## Per-world settings

Every Multiverse world has its own **game rules** (including mob spawning), its own **weather** and its own **clock** (time of
day). A new world takes game rules and time from the vanilla world once. The dimensions of a world (overworld, nether, end) share
game rules and clock. The vanilla dimensions keep the global settings.

`/setworldspawn` sets the spawn of the world in which you enter the command (used for teleport, respawn and portals of the
overworld; a spawn in the nether or end only applies there). Every world gets a spawn automatically: on creation and import, and
for existing worlds as soon as they are used (player join, teleport). The spawn found is stored and stays stable.

PvP, mob spawning, `keep_inventory`, `mob_griefing` and all other game rules can be set per world. For PvP there is also
`/mv world set <world> pvp true|false`.

The normal commands act on the world in which they are executed, e.g. from the console:

```
/execute in multiverse:adventure run gamerule spawn_mobs false
/execute in multiverse:adventure run time set midnight
/execute in multiverse:adventure run weather rain
```

In the game it is enough to enter the commands inside the respective world. Data is stored in the data folder of the world's
overworld (`game_rules.dat`, `world_clocks.dat`, `weather.dat`). Set difficulty with `/mv group set <group> difficulty` or `/mv world set <world> difficulty`.

## Renaming

`/mv world rename <old> <new>` renames a world including nether and end. Players inside are briefly moved to the vanilla world,
the world is unloaded, its folders are moved and it is loaded again under the new name; afterwards the players return to the same
spot. Also adjusted are the group (for the default group including player data), custom portals (location and targets), the world
spawn and dimension names in stored player data (spawn point, death position). Maps and lodestone compasses pointing to the old
world are not adjusted. The vanilla world cannot be renamed.

## Hardcore per world

`/mv world set <world> hardcore true` turns a world into a hardcore world (also on import: checkbox in the dialog or option
`hardcore`): difficulty there is always `hard`, and anyone who dies in that world can only spectate there (spectator mode). The
list of the dead is stored and survives restarts. In other worlds the player plays normally; when leaving the hardcore world they get
their normal game mode back. An op can revive them with `/mv world revive <world> <player>`. Turning it off (`false`) clears the
death list. The hardcore-style heart display changes as soon as you enter the world, but only with the mod on the client. Without the client mod
the hearts stay normal: a server cannot change the hardcore flag on the client after joining. The hardcore rules (spectator mode after
death, difficulty `hard`) still apply.

## Client mod optional

By default portals are **real blocks** (texture, dizzy effect and particles like a nether portal, in 16 colors). For this the mod must
be installed on the server **and** the client. If the mod should **not be required** on the client, set in `config/multiverse.json`
(on the server, or in the game folder for singleplayer):

```
{ "portalBlock": false }
```

and restart. The mod then registers no block and **players without the mod can join**. Portals are shown with colored particles, and
whoever walks in is teleported immediately (no wait and no dizzy effect). Everything else (worlds, groups, commands, menu, travel
points, import, access, world border ...) works without the client mod. Only the hardcore hearts stay
normal without the client mod (see table). When you change the setting, already placed portal blocks disappear when their chunks load; with `true` they are placed again.

**Difference with and without the client mod:**

| | With client mod (`portalBlock: true`, default) | Without client mod (`portalBlock: false`) |
|---|---|---|
| Players without the mod can join | no | yes |
| Portal look | real block, nether portal look in 16 colors | colored particles |
| Entering a portal | wait time and colored dizzy effect | instant teleport |
| Hardcore hearts | change immediately when entering the world | stay normal (hardcore rules still apply) |
| Worlds, groups, commands, menu, travel points, import, access, world border | work | work |

## Custom portals

The chosen box is displayed with a custom animated portal block in 16 colors (like the nether portal) and colored
particles. **The mod must be installed on both server and client.** Whoever enters it is teleported to the target world and only again after leaving the
portal. Targets can be the spawn of a world, exact coordinates or another portal.

**Like a nether portal:** Whoever steps into a portal gets the dizzy effect with the portal's texture in its color and is teleported after the usual wait (4 seconds by default, instantly in creative mode). Set the wait per world with the game rules `players_nether_portal_default_delay` and `players_nether_portal_creative_delay`. The mod must also be installed on the client for this.

**Permissions:** Every portal has the access level `everyone` (default), `op` or `players` (ops and players from the list). In
addition the mod queries the permission node `multiverse:portal/<name>` via the Fabric permissions API. A permissions plugin such
as LuckPerms can use it to allow or deny access to individual players or groups, and its entry takes precedence. It is best to choose
a doorway that is only one block thick in one direction (e.g. 3x3x1).

## Travel points

Besides portals you can travel with **signs, buttons, levers and item frames** (e.g. holding a map). Targets (world,
coordinates, another portal or another travel point) and access work like for portals.

1. `/mv wand` and click the sign, button, lever or frame with the wooden axe.
2. `/mv travel create <name> <world> [x y z]` creates the travel point.
3. Players use it with a right-click. The lever switches briefly and flips back to off by itself after a second.
   Sneaking behaves like vanilla (edit the sign, switch the lever, without traveling).

Bound signs, buttons, levers and frames cannot be broken by players without op rights. If a travel point breaks
(block removed, frame gone), `/mv travel list` shows it as `BROKEN`. Commands: `/mv travel list`, `info`, `delete`,
`tp`, `set <name> target|portal|travel|name|access`, `player <name> add|remove <player>`.
Permission node: `multiverse:travel/<name>`.

## Updates and backups

In the `multiverse/` folder of the world folder the mod keeps a `meta.json` with the mod and data version. When the mod version
changes it copies all JSON files (worlds, groups, portals, travel points, settings) to
`multiverse/backup/<old-version>-<time>/` before loading; the last five backups are kept. If the data comes from a newer version, a
warning appears in the log. The mod does not back up the world data itself (chunks): use your server's usual backup for that.

## Language

Messages are available in German and English. `/mv config language auto` (default): players get the language of their client (German for
a German client language, otherwise English), the console German. `/mv config language de` or `en` forces one language for everyone. The
setting is stored in `<world>/multiverse/config.json`. Translation uses the table
`src/main/resources/data/multiverse/lang/en.json`; if an entry is missing, the German text stays.

## Building / testing

```bash
./gradlew build        # JAR: build/libs/multiverse-0.18.0.jar
./gradlew runServer    # test server (create run/eula.txt with eula=true first)
```

Requires JDK 25.
