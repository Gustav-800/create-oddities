# Create Oddities

A modular companion for Create: small fixes, careful tweaks, and the occasional new machine.

Create Oddities is an early-development addon collection for Create and its addons. Optional integrations only activate when the relevant addon is installed. Long Train Track and the track-placement improvements are always-on content and have no config switch.

## 0.3.1 — Assisted Track Placement & Long-Distance Track Fixes

0.3.1 focuses on making long-distance track construction and curve planning readable:

- **Two-colour track preview**: aligned straight portions keep Create's green preview; unaligned Bezier curves are shown in pink. Invalid placement still uses the original orange warning colour.
- **Smooth green-to-pink transition**: the preview blends over roughly two blocks at each aligned/unaligned boundary instead of a hard seam.
- **Aligned-track HUD**: shows how many aligned track blocks are in the current preview, centred just above the "valid connection" action-bar message.
- **Temporary start-chunk loading**: while a start point is selected for assisted placement, the server keeps a 3×3 chunk area around it loaded for long-distance placement. The ticket is released on placement, cancellation, switching away from the track item, player leaving, or server stop. It is not saved and never becomes a permanent forced chunk.
- **Client preview fallback**: when the start chunk is outside client view distance, the preview uses the stored start data instead of reporting the original block missing.
- **Curve rendering from any point**: placed Bezier curves are rendered from the synced client track graph, so a long curve remains visible while standing in its middle even when endpoint chunks are unloaded. This also removes Create's 192-block endpoint view-distance seam and duplicate rendering.
- **Xaero World Map train-map fix**: Create's Xaero train-map overlay now rasterises non-45 straight edges with their actual slope, so 2:1 Long Train Track edges are no longer drawn as offset 45-degree lines.
- **No new registry entries**: 0.3.1 adds no new blocks or items; all 0.3.0 Long Train Track content remains available.

## 0.3.0 — Long Train Track

0.3.0 adds an eight-direction 2:1 Long Train Track:

- Length `√5` blocks, angle about `26.565°`, four sleepers.
- Eight directed axes with matching models, collision/selection shapes and station overlays.
- Crafted from two Create train tracks into one long train track.
- Works with Create's normal track selection and straight batch placement.
- Connects to ordinary tracks through curves and slopes in both directions.
- Create trains, Loconautics physical trains, stations and wrench relocation work with long tracks.
- Stations on long tracks cannot assemble or disassemble trains, matching ordinary diagonal tracks.
- Wrench removal puts the track directly into the inventory; pickaxe mining works with the proper tool.
- Long-track curve placement item cost is scaled by `√5`.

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
| Xaero's World Map | Optional (for the train-map overlay) |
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

The cable module uses COMMON config so the deployed-blueprint preview and the printed result use the same switch. Long Train Track and the 0.3.1 placement preview/rendering improvements have no config switch.

## Notes

- 0.3.x is an early-development release.
- Existing sensors keep their own stored unit; changing the server default does not rewrite them.
- Because the vanilla max-speed value is an integer, 100 kn (51.44 m/s) uses 51 m/s for the redstone full-scale threshold.
- Station assembly is intentionally unavailable on diagonal and 2:1 tracks.
- 0.3.1's placement preview, HUD, curve rendering and Xaero train-map fix are client-side visuals. The start-chunk ticket is a temporary server-side guarantee and is not persisted.
- The 0.3.1 curve renderer uses the client track graph; if the train-map graph is unavailable, curve visuals may be missing even though the train graph keeps working.

## Links

- Source: https://github.com/Gustav-800/create-oddities
- Issues: https://github.com/Gustav-800/create-oddities/issues
- License: MIT

Development note: parts of the code and documentation were drafted with AI assistance, then reviewed, tested and edited by the author. The mod does not use generative AI at runtime.
