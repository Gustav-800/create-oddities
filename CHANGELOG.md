# Changelog

## 0.3.2 — Unreleased

### Added

- Optional Distant Horizons integration: when Distant Horizons is installed, simplified track-graph geometry is rendered as custom DH LOD boxes beyond the normal client view distance. This covers aligned tracks, 2:1 Long Train Tracks and Bezier curves from the synced client track graph.
- Client config `modules.distant_horizons_track_lod.enabled` can disable the DH track LOD integration.
- Replaced the DH box LOD for straight tracks with a custom far-track renderer that reuses Create's original 	ie/leftSegment/
ightSegment models and textures; broken/old DH box groups are no longer built.
- Distant Horizons is an optional client-side dependency; the module is skipped when DH is absent or incompatible.
- When the module is enabled, DH's native voxel LOD is told to ignore all Create `TrackBlock` entries (including Long Train Track), so aligned and curved tracks are rendered only by the custom LOD geometry.

- Added an independent server-side wrench module: right-click two aligned track blocks with Create's wrench, then sneak-right-click air to remove both blocks and the aligned/Bezier track between them; items and curve/girder items are returned to the inventory. On loops the shortest physical arc is selected. Controlled by `modules.wrench_track_removal.enabled`.

### Notes

- The 0.3.2 scope is the Distant Horizons far-track rendering work only. The servo transmission is deferred to 0.3.3.
- Performance work for 0.3.2: the client track-graph curve renderer now submits only visible curve segments, and DH track LOD density/cache work is tracked as part of the same release.

## 0.3.1 — 2026-12-26

### Added

- Assisted track placement preview now distinguishes aligned and unaligned sections: straight/aligned portions keep Create's green preview, while Bezier curve portions are rendered in pink. Invalid placement keeps the original orange warning colour.
- Zero-length green endpoint caps are hidden on curves, so the green/pink preview boundary no longer overlaps.
- Curve previews now blend from green at each aligned endpoint into pink over a short transition (~2 blocks), so the green straight preview and pink curve meet smoothly.
- The HUD now shows the number of aligned tracks in the current preview (`Aligned tracks` / `对齐轨道`), useful when a large curve's aligned section is hard to see. The text is centred just above the action bar ("valid connection") message, avoiding the sprint tip below it.
- While a start point is selected for assisted track placement, the server keeps a 3×3 chunk area around the start block loaded. The ticket is released on placement, cancellation, switching away from the track item, player leaving, or server stop. The client preview falls back to the stored `ConnectingFrom` data when the start chunk is outside view distance.

### Fixed

- A placed Bezier curve now renders from the loaded endpoint when the primary/start chunk is unloaded. This was an intermediate fix; final 0.3.1 rendering uses the client track graph for all curves.
- Curve rendering is unified through the already-synced client track graph (`CreateClient.RAILWAYS`); endpoint block entity curve rendering is suppressed. A curve is visible from any point along it, independent of endpoint chunks and Create's 192-block TrackRenderer view distance.
- Create's Xaero World Map train-map overlay now rasterises non-45 straight edges with their actual slope. 2:1 Long Train Track edges no longer appear as offset 45-degree lines.
- The aligned-track HUD count uses the straight extension counts (`end1Extent + end2Extent`), avoiding an off-by-one when the start chunk is not loaded on the client.

### Notes

- Preview colours, the HUD, endpoint curve rendering and the Xaero map fix are client-side.
- The start-chunk ticket is a temporary server-side region ticket: it is not saved and never becomes a permanent forced chunk.
- No new registry entries are added in 0.3.1; all 0.3.0 Long Train Track content remains unchanged.

## 0.3.0 — 2026-12-20

### Added

- Long Train Track (`create_oddities:long_train_track`): a 2:1 track with `√5` length, four sleepers, custom block/item and a 2 Create tracks → 1 Long Train Track recipe.
- Eight directed orientations with matching OBJ models, collision shapes, selection shapes and custom 26.565° selection outline.
- Straight batch placement through Create's normal track selection flow; target orientation follows the player's look.
- Curve/slope connections with ordinary Create tracks, train traversal (including Loconautics physical trains), station targeting and wrench relocation.
- Loot table for the long track; tagged `minecraft:mineable/pickaxe` and `create:block/tracks` related tags.
- Unit contract tests for long-track models, blockstate, recipe, loot, tags and mixins.

### Fixed

- Long-track endpoints are now discoverable by Create's `TrackNodeLocation` graph walker via a 3×3 neighbor expansion.
- Long-track curve placement item cost is scaled by `√5`; ordinary track costs are unchanged.
- Station overlay orientation now uses the long track's real 2:1 axis instead of the `PD` placeholder's 45° axis.
- Survival wrench removal and pickaxe drops work; direct mining still obeys Create's tool requirement.

### Notes

- Long tracks are still static blocks, not arbitrary-angle Bezier anchors; the eight directions cover the same four 2:1 axis lines in both directions.
- Like ordinary diagonal Create tracks, stations cannot disassemble or assemble trains on a long track.
- The long-track OBJ geometry is a heavily modified derivative of Create's train-track geometry; Create textures are referenced at runtime and are not copied into the jar.
- Known cosmetic limitation: the curve-to-long-track sleeper phase is not fully matched to Create's curve tie sampling.

## 0.2.2 — 2026-12-05

### Added

- Encased-shaft-in-fence technical block: right-click a vanilla fence/bars or Create metal bars with a Create shaft to combine them.
- The block keeps the original fence/bars appearance, connection model and waterlogged state; it has no BlockItem and does not appear in the creative inventory.
- A compact 8x8x8 authored bearing sleeve hides the fence/shaft intersection; axis ends and side faces use separate UV regions.
- Supported blocks: all vanilla fences/bars and Create andesite/brass/copper bars.
- Common/server config `modules.fence_encased_shaft.enabled`.

### Changed

- Updated the mod icon and added an uncropped MC百科 cover.
- Gradle is now the canonical build; `build.gradle` resolves Create/Ponder/Flywheel/Registrate and uses Aeronautics only as compile-only input.
- Version is maintained in `gradle.properties`; the TOML version resolves from the jar manifest.
- Deterministic jar output for both Gradle and `build.ps1`.
- Added unit tests, packaging checks, GitHub Actions build and tag release workflows.

### Notes

- 0.2.2 is still an early-development 0.x build.
- The technical block is created by conversion only. Breaking it returns the original fence/bars and the shaft; wrenching removes only the shaft and leaves the fence/bars in place.
- Left-click returns both parts; a wrench removes only the shaft and keeps the fence/bars in place.
- R1 (rail angles) remains scheduled separately.

## 0.2.1 — 2026-11-28

### Added

- Create: Crafts & Additions wire nodes are preserved when printing Create blueprints.
- CCA wire endpoints are rotated/mirrored with the blueprint in both the deployed hologram and the printed result.
- CCA is an optional dependency; the cable module and its mixins are skipped when it is absent.
- Common config: `config/create_oddities-common.toml` with `modules.cable_blueprint.enabled`.

### Changed

- The cable module uses COMMON config so client preview and server printing use the same switch.
- `build.ps1` now writes a fixed jar timestamp; repeated builds of the same sources produce the same SHA-256.
- The shaft encasing fences/railings feature is planned for 0.2.2 as a content module.

### Notes

- 0.2.x is an early-development version.
- The deployed-blueprint hologram and the printed result support mirrored and rotated blueprints.
- The shaft encasing feature is planned for 0.2.2. It is a technical block and does not appear in the creative inventory.

## 0.2.0 — 2026-11-28

### Added

- Module framework: each feature is an `OddityModule` with availability, enable/disable and initialization checks.
- Client config `config/create_oddities-client.toml` and server config `config/create_oddities-server.toml`.
- Per-sensor unit selector on the Aeronautics velocity sensor: side value box opens Create's native `ValueSettingsScreen`.
- Units: m/s, km/h and knots. The setting is stored per block entity and synced through Create's value-settings packet.
- Speed-display conversion covers the max-speed value box, the display-link output and the Cyber Goggles tooltip.
- Max-speed setting limits are unit-specific: 50 m/s, 180 km/h, 100 kn; the slider shows six equal milestones.
- Module manager logs disabled/unavailable modules and isolates initialization failures.

### Changed

- Typewriter keyguard migrated into the module framework.
- Typewriter can be disabled via `modules.typewriter_keyguard.enabled`.
- Speed-display module is server-side data; `modules.speed_display.default_unit` only supplies the default for new sensors.
- Speed sensor logic now runs on both sides; typewriter code remains client-only.

### Notes

- CCA cable blueprint fix moved to 0.2.1.
- CBCAT already provides `disablePhysicRework` (default true); use that upstream config instead of a duplicate toggle.
- Because the vanilla max-speed value is an integer, 100 kn (51.44 m/s) uses 51 m/s for the redstone full-scale threshold.
- Create Oddities config-menu labels are localized through a small Catnip label Mixin; other mods' labels are untouched.
- Content modules will freeze their enabled state at world load; the lifecycle contract is documented in `docs/MODULE-LIFECYCLE.md`.
- This is still an early-development build; the module loader/config API may change before 1.0.0.

## 0.1.2 — 2026-11-22

### Fixed

- Keys outside the typewriter's 68 bindable keys are now passed through while the
  typewriter is active. This restores screenshots, fullscreen and the other
  function-key actions. The bindable set remains the 68 keys exposed by Simulated's
  key editor; F1-F12, Insert, Home, numpad, PrintScreen and media keys are not captured.
- F3 debug combos now work: while F3 is held, the second key is passed through
  instead of being captured by the typewriter.
- Esc still exits the typewriter; F11 still toggles fullscreen.

### Changed

- Updated `neoforge.mods.toml` description to the 0.1.2 behavior.
- Updated README, issue template and release metadata for the current dependency
  policy (only Create is required; Create: Aeronautics / Simulated is optional).

## 0.1.1 — 2026-11-21

### Fixed

- F11 now toggles fullscreen while the typewriter is active. The event is handled
  at the head of `KeyboardHandler#keyPress` and cancelled, so Simulated's later
  handler cannot consume it.
- F3 remains explicitly available for debug combos; the old F11 constant
  accidentally pointed at F3 (292) instead of F11 (300).
- F2 is no longer a special exception; the declared allowed keys are Esc, F3 and F11.

### Changed

- Project renamed to **Create Oddities / 机械动力：奇思妙想**.
- Internal mod id changed from `every_key_a_gem` to `create_oddities`.
- Create is now the only required mod dependency; Simulated is optional and the
  typewriter module disables itself when Simulated is absent.
- Scope expanded from the typewriter keyguard to a modular collection of fixes,
  tweaks, and additions for Create and its addons.
- Added `ROADMAP.md` and updated the README with the module/config/dependency policy.

### Planned

- 0.2.0: module loader/config, CCA blueprint cable fix, CBCAT ballistics toggle,
  Aeronautics speed units.
- 0.3.0: smooth transmission animation, CBCMW recipes, dynamic stress model.
- 0.4.0: Aeronautics bearing stress, chain-powered piston.

## 1.0.0 — 2026-10-18

### Added

- Client-side keyguard for the Create: Aeronautics wireless redstone typewriter.
- Keyboard events are claimed at the head of `KeyboardHandler#keyPress` while the
  typewriter is active or while binding a key from a typewriter item.
- Keys are forwarded to Simulated's typewriter handler before being cancelled.
- `Esc` exits the typewriter; `F2` and `F11` remain available.
- Reflection-based Simulated integration: the addon fails open if the installed
  Simulated version changes its API.

### Requirements

- Minecraft 1.21.1
- NeoForge 21.1.228+
- Create: Aeronautics 1.3.2+ (Simulated 1.3.2+)
- Client only
