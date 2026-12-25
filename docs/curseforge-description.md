# Create Oddities

A modular companion for Create: small fixes, careful tweaks, and the occasional new machine.

Create Oddities is an addon collection for Create and its addons. Optional integrations activate only when the relevant addon is installed; the base mod continues to work without them. Bug fixes, balance tweaks and new content are organized as behavior modules, content modules or always-on content.

## Track Construction & Railway Integration

- **Long Train Track**: a 2:1 long railway piece with `√5` length, four sleepers and eight directed orientations. It can be crafted from Create train tracks, batch-placed with Create's track placement flow, and connected to ordinary tracks through curves and slopes.
- **Train compatibility**: Create trains, stations, signals and wrench relocation work with long tracks, including Loconautics physical trains. Like ordinary diagonal tracks, stations on long tracks cannot assemble or disassemble trains.
- **Assisted track placement preview**: aligned straight sections use Create's green preview; unaligned Bezier curves are shown in pink, with a smooth green-to-pink transition at the boundary. Invalid placement keeps the orange warning colour.
- **Aligned-track HUD**: displays how many aligned track blocks are in the current placement preview.
- **Long-distance placement**: while a start point is selected, the server temporarily keeps a 3×3 chunk area around it loaded. The guarantee is released on placement, cancellation, switching away from the track item, player leaving, or server stop. It is not saved and never becomes a permanent forced chunk.
- **Unloaded-start preview**: when the start chunk is outside the client's view distance, the preview continues from the saved start data instead of reporting the original block missing.
- **Long-curve rendering**: all placed Bezier curves render from the synced client track graph, so a long curve remains visible from any point along it even when endpoint chunks are unloaded. This also avoids duplicate rendering and endpoint view-distance seams.
- **Xaero World Map train map**: Create's train-map overlay draws non-45 straight track edges with their real slope, so 2:1 long-track lines align correctly with the rest of the network.

## Other Features

- **Encased shafts in fences and bars**: right-click a vanilla fence/bars or Create metal bars with a Create shaft to create a combined technical block. The block keeps the fence/bars appearance, connections and waterlogged state. Wrenching removes only the shaft; breaking returns both. No item is registered.
- **Velocity sensor units**: with Create: Aeronautics / Simulated installed, each velocity sensor can be switched between `m/s`, `km/h` and `kn`; the setting syncs to the max-speed value box, display links and goggles. Unit-specific max-speed limits are supported.
- **Wireless typewriter keyguard**: while the typewriter from Simulated is active, keys bound to it remain captured while non-bindable keys pass through. Esc exits, F11 toggles fullscreen and F3 debug combinations work.
- **Blueprint wire support**: with Create: Crafts & Additions installed, wire nodes are preserved in Create blueprints and rotate/mirror with the schematic, including the deployed-blueprint preview.

## Requirements

| | |
| --- | --- |
| Minecraft | 1.21.1 |
| NeoForge | 21.1.228 or newer |
| Java | 21 |
| Create | 6.0.10 or newer |
| Create: Aeronautics / Simulated | Optional |
| Create: Crafts & Additions | Optional |
| Xaero's World Map | Optional (train-map overlay) |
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

Long Train Track, the assisted-placement preview, the HUD, the temporary start-chunk ticket and the client track-graph curve renderer have no config switch. The cable module uses COMMON config so the deployed-blueprint preview and the printed result use the same switch.

## Notes

- Existing sensors keep their own stored unit; changing the server default does not rewrite them.
- Because the vanilla max-speed value is an integer, 100 kn (51.44 m/s) uses 51 m/s for the redstone full-scale threshold.
- The long-track model is a heavily modified derivative of Create's train-track geometry; Create textures are referenced at runtime and are not bundled.
- The start-chunk ticket is transient; no forced chunks are persisted to the world.
- Curve visuals rely on the client track graph. If that graph is unavailable, trains still operate but curve visuals may be missing.
- See the project Changelog for the current version's exact changes.

## Links

- Source: https://github.com/Gustav-800/create-oddities
- Issues: https://github.com/Gustav-800/create-oddities/issues
- Releases: https://github.com/Gustav-800/create-oddities/releases
- License: MIT

Development note: parts of the code and documentation were drafted with AI assistance, then reviewed, tested and edited by the author. The mod does not use generative AI at runtime.
