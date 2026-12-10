# Changelog

Format: [Keep a Changelog](https://keepachangelog.com/). Versions before 1.0 are betas.

## 0.31.1
### Changed
- Travel points (sign, button, lever, item frame) no longer play the portal sound when teleporting.

## 0.31.0
### Added
- The client mod is optional: with `{ "portalBlock": false }` in `config/multiverse.json` no block is registered, portals are shown with colored particles and players without the mod can join.

## 0.29.3
### Fixed
- Sleeping, monster spawning and sunburn in a Multiverse world now follow the world's own time instead of the vanilla world's.

## 0.29.2
### Fixed
- Importing a save keeps worn armor and the offhand item (Minecraft 26.x stores them in `equipment`).

## 0.29.0 - 0.29.1
### Added
- Portals behave like nether portals: dizzy screen effect with the portal's texture in its color, a wait before teleporting (game rules `players_nether_portal_default_delay` / `players_nether_portal_creative_delay`).

## 0.28.0 - 0.28.2
### Added
- Per-world access (`/mv world set <world> access ...`), spawn protection, `/mv version`, optional world-name display when switching worlds.
- `/mv back` is remembered across restarts.
### Fixed
- `/mv back` no longer sends you straight back into a portal.

## 0.27.0
### Added
- World border per world (`/mv world set <world> border`).

## 0.26.0
### Added
- Hardcore hearts update immediately when entering or leaving a hardcore world.

## 0.25.0 - 0.25.2
### Added
- `/mv back`, shortened `/mv menu` and `/mv tp` suggestions.

## 0.24.0 - 0.24.1
### Added
- `/mv world reset`, `/mv menu`.
### Changed
- No chat message when teleporting or when a world is loaded automatically.

## 0.23.0
### Added
- Player data of other mods is separated per group (aspect `moddata`).
- Empty worlds are unloaded automatically and loaded on demand.
- Import from zip files, download links and Paper server folders.
- Temporary worlds for minigames and events.

## 0.22.x
### Added
- Travel points: signs, buttons, levers and item frames teleport (`/mv travel ...`).

## 0.20.0 - 0.21.x
### Added
- Portals are real blocks in 16 colors using the nether portal texture and particles.

## 0.1 - 0.19
- Worlds with Nether and End, groups with separate player data, per-world settings (time, weather, rules, difficulty, spawn, hardcore), custom portals, import, rename/clone/unload/load, German and English messages.
