# Elevators 0.7.0

Interior and exterior lifts for a Java/libGDX survival/building game, as a mod for EdenModLoader **0.9.6** or newer (the mod itself needs loader API 2 / 0.7.0+).

## Features

- **Elevator Base Compartment** (Build menu > Base > Living Compartment): looks like a normal Base Compartment from outside, with an Interior Door on the side facing you when you place it and a large cabin inside. Snaps like a compartment. Stack as many as you like: they form one shaft with one cabin, and every level is a floor. Place it next to your Base Compartments and walk straight through the door into the cabin. Call panel outside next to the door; inside, use the panel (two floors = ride, three or more = pick a floor). The door only opens when the cabin is there.
- **Exterior Elevator** (Build menu > Foundations > Detail parts): a metal cabin in a lattice support tower that grows up to the highest call station.
- **Elevator Call Station** (Detail parts): place one on every floor where the Exterior Elevator should stop, including the bottom one, on the floor in front of the elevator. Use it to call the cabin.
- Cabins ride smoothly (about 3 blocks per second), carry you along, ring a bell on arrival and stay at that floor so you can walk out. Cabin roofs are solid.
- F8 (or `/mods` in chat) opens the mod menu: switch Elevators off or on live. While off, the pieces leave the build menu and placed elevators don't ride, but everything stays in your save.
- Singleplayer only. Normal build costs, taken from comparable game pieces.

## Requirements

- EdenModLoader **0.9.6 or newer** (loader API 2).
- Two builds: "Elevators (1.11)" for the regular game, "Elevators (1.11d beta)" for the Steam beta.

## Install

This repository is the source. Built release zips can be added on GitHub later.

1. Close the game.
2. After building (see `build.sh`), copy the public `elevators` folder into `C:\EdenMods\mods\` for the regular 1.11 game, so you have `C:\EdenMods\mods\elevators\mod.json`.
3. Copy the beta `elevators` folder into `C:\EdenMods [BETA]\mods\` for the Steam 1.11d beta.
4. Start the game with EdenModLoader 0.9.6 or newer and press F8 to confirm Elevators is listed and on.

Uninstall: delete the `elevators` folder (placed elevators then show as "Missing item"; switching the mod off with F8 instead keeps them safe).

## Build

You need JDK 17+, unclashed local copies of the game jars (see `build.sh`; do not add game jars to this repository) and `EdenModLoader.jar` 0.9.6+. Public source is in `src/`; the 1.11d beta source (renamed UI classes) is in `beta/src/`. Descriptors, menu data and the generated models are in `data/`. The Python generators that built those models are in `models/` (they do not include or copy game meshes; at runtime the Base Compartment walls and Interior Door are referenced from your own game installation). Official ASM 9.7.1 jars used at compile time are in `tools/lib/`.

## Known limitations

- One cabin per shaft. While riding you can't walk and the cabin passes through floors, so keep an opening in floors above an Exterior Elevator.
- After loading a save a cabin starts at the bottom (or at your floor if you stand in its shaft).
- Old standalone Interior Elevators from earlier versions still work but can't be built any more.

## License

See [LICENSE](LICENSE) and [CREDITS-LICENSE.txt](CREDITS-LICENSE.txt). All rights reserved unless stated otherwise. The elevator models in `data/models` were generated for this mod. No game files are included.

Unofficial community project for Eden Crafters. Not affiliated with, endorsed by or supported by Osaris Games.
