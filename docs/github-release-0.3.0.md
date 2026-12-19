# Create Oddities 0.3.0 — Long Train Track

This beta adds the 2:1 Long Train Track and finishes its Create railway integration.

## Added

- **Long Train Track** (`create_oddities:long_train_track`): `√5`-block length, four sleepers, eight directed orientations.
- Crafted from 2 Create train tracks into 1 Long Train Track.
- Straight batch placement through Create's regular track selection, including normal curve connections to ordinary tracks.
- Full train traversal with Create trains and Loconautics physical trains.
- Station targeting and station overlay support; station assembly remains disabled like ordinary diagonal tracks.
- Wrench relocation onto long tracks.
- Survival support: wrench removal puts the track directly into the inventory; pickaxe mining uses the correct mining speed and drops the item.
- Eight matching OBJ models, directional collision/selection shapes and custom 26.565° selection outlines.

## Notes

- Long tracks are fixed 2:1 static blocks, not an arbitrary-angle anchor/Bezier system.
- Curve-to-long-track sleeper phase is not fully matched to Create's curve tie sampling; this is a cosmetic limitation.
- The long-track OBJ geometry is a heavily modified derivative of Create's train-track geometry. Create textures are referenced at runtime and are not copied into the jar.
- Existing 0.2.2 encased shafts, 0.2.1 CCA blueprint support, 0.2.0 speed units and typewriter keyguard remain available.

## Requirements

Minecraft 1.21.1, NeoForge 21.1.228+, Create 6.0.10+. Create: Aeronautics / Simulated and Create: Crafts & Additions are optional.

## SHA-256

`A57F9FC5339C80D91D98A218A9451129EB3195555F26898A34AEA2AD041384E9`

## CurseForge

CurseForge Beta file ID: [10448312](https://www.curseforge.com/minecraft/mc-mods/create-oddities/files/10448312)

