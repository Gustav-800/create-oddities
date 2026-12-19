# Create Oddities

A modular companion for Create: small fixes, careful tweaks, and the occasional new machine.

Create Oddities is an early-development addon collection for Create and its addons. Most fixes and tweaks are separate modules; optional integrations only activate when the relevant addon is installed. Long Train Track is always-registered content and has no config switch.

## 0.3.0 — Long Train Track

0.3.0 adds an eight-direction 2:1 Long Train Track:

- Length `√5` blocks, angle about `26.565°`, four sleepers.
- Crafted from two Create train tracks into one long train track.
- Works with Create's normal track selection and straight batch placement.
- Connects to ordinary tracks through curves and slopes in both directions.
- Create trains, Loconautics physical trains, stations and wrench relocation work with long tracks.
- Stations on long tracks cannot assemble or disassemble trains, matching ordinary diagonal tracks.
- Wrench removal puts the track directly into the inventory; pickaxe mining works with the proper tool.
- Eight directed axes with matching models, collision/selection shapes and station overlays.

The long-track geometry is a heavily modified derivative of Create's train-track geometry; Create textures are referenced at runtime and are not bundled.

## Previous features

- **0.2.2**: Encased-shaft technical block for vanilla fences/bars and Create metal bars; no item, conversion-only. Updated icon/cover and Gradle/CI build pipeline.
- **0.2.1**: Create: Crafts & Additions wire nodes are preserved in blueprints, including rotation/mirroring. Optional CCA dependency.
- **0.2.0**: Module/config framework; Wireless typewriter keyguard; per-sensor velocity unit selector (`m/s`, `km/h`, `kn`) with unit-specific max-speed limits.
- **0.1.x**: Typewriter keyguard fixes and the `create_oddities` mod id migration.

## Requirements

| | |
| --- | --- |
| Minecraft | 1.21.1 |
| NeoForge | 21.1.228 or newer |
| Java | 21 |
| Create | 6.0.10 or newer |
| Create: Aeronautics / Simulated | Optional |
| Create: Crafts & Additions | Optional |
| Side | Client + Server |

Only Create is required. Optional modules disable themselves when their addon is absent.

## Config

- `config/create_oddities-client.toml`
  - `modules.typewriter_keyguard.enabled`
- `config/create_oddities-common.toml`
  - `modules.cable_blueprint.enabled`
- `config/create_oddities-server.toml`
  - `modules.speed_display.enabled`
  - `modules.speed_display.default_unit`
  - `modules.fence_encased_shaft.enabled`

Long Train Track has no config switch. The cable module uses COMMON config so the deployed-blueprint preview and the printed result use the same switch.

## Notes

- 0.3.x is an early-development release.
- Existing sensors keep their own stored unit; changing the server default does not rewrite them.
- Because the vanilla max-speed value is an integer, 100 kn (51.44 m/s) uses 51 m/s for the redstone full-scale threshold.
- Station assembly is intentionally unavailable on diagonal and 2:1 tracks.

## Links

- Source: https://github.com/Gustav-800/create-oddities
- Issues: https://github.com/Gustav-800/create-oddities/issues
- License: MIT

Development note: parts of the code and documentation were drafted with AI assistance, then reviewed, tested and edited by the author. The mod does not use generative AI at runtime.
