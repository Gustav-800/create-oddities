# Test report / 测试记录

## M1 far-rendering LOD development build (unreleased)

| | |
| --- | --- |
| Artifact | `create-oddities-0.3.2.jar` (local M1 development build) |
| Size | 382,163 bytes |
| SHA-256 | `C87ADAF75B6BA4BFB524ED51209ABB11DEF1C8C0B5DEBC478653586CB4FF8C31` |
| Built with | Local Gradle `clean build` (Windows checkout); Java 21 |
| Status | Build passed; 26 tests across 5 suites passed (forced rerun); awaiting in-game verification |

### M1 scope

- Client preset enum `modules.distant_horizons_far_rendering_preset` (`PERFORMANCE` / `BALANCED` / `QUALITY`); existing far-rendering boolean key and default unchanged.
- Far carriage LOD selection by projected screen diameter and distance with hysteresis: FULL keeps the existing model, bogeys, actors, smoke and couplings; BOX draws an oriented coloured box from the carriage's local bounds; DOT draws a camera-facing coloured quad. Non-FULL carriages skip body layers, bogeys, actors, smoke and couplings.
- `FarTrackLineRenderer`: beyond the preset target, the full straight/curve track models are drawn only up to the track-line distance and per-region coloured line batches cover the far range inside the DH pass (brass for Long Train Track, steel colour otherwise). Bezier lines are sampled from Create's baked curve segments; straight edges are split into short pieces. On failure the full models cover the full distance again.
- New tests: `FarRenderLodTest` (9 tests) covering projection maths, raw thresholds for each preset, distance caps, hysteresis promotions/demotions, preset monotonicity and dot radius clamping.
- Existing 17 tests still pass: 26 tests, 0 failures, 0 errors, 0 skipped.
- In-game verification of the preset dropdown, BOX/DOT transitions and far track lines is still pending (author tests in game).

## 0.3.2 release build

| | |
| --- | --- |
| Artifact | `create-oddities-0.3.2.jar` |
| Size | 362,722 bytes |
| SHA-256 | `68E4918214AA800E9F9A7BD41F35393E2A460A074D1A8E9A52613D308B1E1371` |
| Built with | GitHub Actions release workflow (`./gradlew clean build`, Linux LF checkout); Java 21 |
| Status | Build, unit tests and contract tests passed; in-game checks completed during development |
| CurseForge | Beta upload approved; file ID `10762304` (filename `create-oddities-0.3.2.jar`; CDN download verified against the CI SHA-256) |

### Automated

- Local Gradle `clean build` in ASCII path (Windows checkout) passed: 17 tests across 4 suites (packaging contract, speed unit, cable wire-node transform, long-track contract)
- Forced test rerun (`./gradlew test --rerun-tasks`) passed: 17 tests, 0 failures, 0 errors
- GitHub Actions release workflow run [52338125190](https://github.com/Gustav-800/create-oddities/actions/runs/52338125190) succeeded: Build and test, Verify tag and version, Create GitHub release
- Release assets: `create-oddities-0.3.2.jar` (362,722 bytes) and `create-oddities-0.3.2-sources.jar` (205,703 bytes); local Windows jar is 363,251 bytes because of CRLF/LF differences
- Jar manifest `Implementation-Version: 0.3.2`

### Manual checks during 0.3.2 development

- Distant Horizons far tracks, far trains/bogeys, couplings and smoke rendering, including DH cloud/terrain occlusion
- DH far-train rendering switch: client off stops rendering and snapshot subscription; stale snapshots expire after about 2 seconds when no new snapshots arrive
- Track placement preview optimization and aligned-track HUD switches
- Wrench batch removal: equivalent-track limit counts Bezier curves; right-clicking a selected block deselects it; darker selected frames; curve-junction outline and outside end caps
- CLIENT/SERVER config split with no COMMON config; single-switch modules are plain booleans under their parent group for inline toggles

### Known notes

- No new blocks or items were added in 0.3.2.
- CurseForge 0.3.2: the earlier uploads (`10682822` with the wrong filename, and `10682923` rejected as its duplicate) are superseded; the corrected `create-oddities-0.3.2.jar` was approved as file ID `10762304`, and the CDN download matches the CI SHA-256.

## 0.3.2 custom far-track renderer prototype

| | |
| --- | --- |
| Artifact | `create-oddities-0.3.2.jar`（开发原型） |
| Size | 363251 bytes |
| SHA-256 | `15D1F3B92DE7676B6CD1FBE99AEDDFC4141D8EFADA95388856EF98BF0D9CE338` |
| Status | 0.3.2 wrap-up: compile and existing tests passed; awaiting in-game config-switch confirmation |

- `TrackGraphStraightRenderer` added for unloaded straight track edges
- Static far tracks now render their real block models (straight, 45-degree diagonal, long 2:1 and slope); far culling follows DH render distance and uses the track block midpoint for chunk ownership
- Old DH box LOD builder no longer runs; `DistantHorizonsTrackLod` only keeps the native-track exclusion logic
- Far rendering is now gated by DH availability, module config, DH LOD rendering enabled and a valid DH render distance
- Far static tracks and curve segments are bounded by DH render distance; unloaded models use full-sky lighting
- DH native track exclusion uses block IDs (matching DH defaults); tag-based exclusion was removed after it turned out to re-enable native tracks
- Far static/curve draws explicitly enable depth test and depth mask
- Static far models now submit through vanilla MultiBufferSource.BufferSource instead of the shared Catnip buffer
- Static and curve far geometry now uses frustum culling; curve data is precomputed per graph version
- Preload TrainMapLongTrackRenderer during client setup to avoid Mixin ClassNotFoundException after a running-game jar replacement
- Bezier curves are baked into per-curve static VertexBuffers and drawn with distance/frustum culling
- Curve VBO drawing uses event.getModelViewMatrix() (full RenderSystem view rotation) plus world translation
- Removed per-block frustum culling for static far tracks; added state mismatch diagnostics
- Straight graph edges are expanded along their block axis into every physical track-block position before rendering
- Static far tracks are baked into per-chunk VBOs; loaded chunks beyond vanilla view distance are rendered to close the seam
- Added independent wrench continuous removal mode with red wireframe path preview, air-click and item-switch exit, weighted shortest-arc selection on loops
- Wrench preview now syncs block states and outlines static diagonal/slope/long tracks with rotated Create long-track shapes; Bezier curves use sampled left/right rail polylines and cross ties instead of cubes
- Wrench outline is drawn with 3px red lines, depth testing disabled while the mode is active, and the original block highlight is cancelled to avoid the black/double outline flicker
- Reverted to the early stable rendering path: static aligned tracks use the real blockstate VBO overlay and normal chunk models remain visible; removed the hidden-original TrackBlock mixin and the DH depth bridge
- Wrench outline is 3px red, depth-test disabled while the mode is active, and the original block highlight is cancelled
- Bezier curves use sampled left/right rail polylines plus cross ties instead of cubes

- Aligned tracks now use the same synthetic straight-Bezier partial-model geometry as curves; normal chunk TrackBlock models are hidden client-side while the custom renderer owns them
- Long Train Tracks keep their 2:1 blockstate meshes; all other static shapes use the partial-model path
- Creative-mode wrench removal returns no items
- 0.3.2 scope is now DH far-track rendering and the track-editing experience

## 0.3.2 in-game verification (2026-12-26)

| | |
| --- | --- |
| Artifact | `create-oddities-0.3.2.jar` |
| SHA-256 | `3B8CDAAD83E97FFDD8BA4AD522BC1C858250AF0F340AB61DA752A103C40A8A88` |
| Result | No Create Oddities errors or crashes in the current test run |

- DH LOD: `built 182 groups with 92068 boxes (nodes=188, edges=116, version=71)`
- Long curve culling: length 1029, total segments 2059; visible segments ranged from 134 to 1015 as the player moved, confirming segment culling works
- Startup `DH renderer is not ready` was transient; the LOD built about one second later
- The 10:13 crash report (`PrintSession` NoClassDefFoundError) came from a prior jar; the current jar contains `dev/createoddities/module/cable/PrintSession.class` and the current run has no such crash
- Other log errors from dndecor/railways/tracks tags, Sable, WorldEdit and Quark are unrelated to Create Oddities
- Performance note: 92,068 LOD boxes is high; DH LOD box-density optimization remains part of 0.3.2

## 0.3.2 DH track LOD prototype

| | |
| --- | --- |
| Artifact | `create-oddities-0.3.2.jar`（开发原型，不是正式发布包） |
| Size | 181,156 bytes |
| SHA-256 | `21688A4F72291CFE2655A33EAA8976C9910F20ADF3718E32D4DA290F6E08A989` |
| Built with | Gradle build in ASCII path; Java 21 |
| Status | Compile and existing tests passed; waiting for in-game Distant Horizons verification |

### Added

- Optional `DistantHorizonsTrackLod` client integration using DH API 7.2.0 custom box groups
- Client config `modules.distant_horizons_track_lod.enabled`

### Notes

- The jar contains no Distant Horizons classes; only the API is a compile-only dependency.
- 0.3.2 still needs the servo transmission before release.

## 0.3.1 release build

| | |
| --- | --- |
| Artifact | `create-oddities-0.3.1.jar` |
| Size | 164,426 bytes |
| SHA-256 | `06452CE44BDDF5091C2FB8F885293252B327A5F8962E1776A972EAEC341FBE77` |
| Built with | GitHub Actions release workflow (`./gradlew clean build`, Linux LF checkout); Java 21 |
| Status | Build, unit tests and contract tests passed; in-game checks completed during development |
| CurseForge | Beta upload approved; file ID `10762300` (corrected filename `create-oddities-0.3.1.jar`; old `10604695` deleted; CDN download verified against the CI SHA-256) |

### Automated

- Existing packaging contract, speed unit, wire transform and long-track contract tests
- Mixin config validation covers the new client mixins (`TrackPlacementPreviewMixin`, `TrackRendererCurveMixin`, `TrackVisualCurveMixin`, `TrainMapLongTrackMixin`)

### Manual checks during 0.3.1 development

- Green/pink assisted-placement preview, gradient transition, aligned-track HUD count
- Start-point 3×3 temporary chunk loading and release on selection changes
- Client preview when the start chunk is unloaded
- Curve visibility from the middle of a long curve and Xaero train-map 2:1 line rendering

### Known notes

- The 0.3.1 Xaero train-map fix and unified client-track-graph curve renderer were verified during development.
- No new registry entries were added in 0.3.1.

## 0.3.0 build

| | |
| --- | --- |
| Artifact | `create-oddities-0.3.0.jar` |
| Size | 142,102 bytes |
| SHA-256 | `A57F9FC5339C80D91D98A218A9451129EB3195555F26898A34AEA2AD041384E9` |
| Built with | GitHub Actions release workflow (`./gradlew clean build`, Linux LF checkout); Java 21 |
| Status | Build, unit tests and contract tests passed; in-game checks completed and confirmed |
| CurseForge | Beta upload accepted; file ID `10448312` |

> The release asset above is the GitHub Actions LF-checkout build. A local Windows CRLF checkout produced a different jar hash (`859AD384...`) with identical entries/content aside from line endings.

### Automated

- Existing unit tests: packaging contract, speed unit, wire node transform
- New `LongTrainTrackContractTest`: 8 model files, blockstate models, recipe, loot table, pickaxe tag, translations, declared mixin classes

### Manual checks completed in game

- Eight direction placement and model/collision/outline alignment
- Straight batch placement and normal curve placement
- Curve connections between normal tracks and long tracks in both directions
- Create train traversal; Loconautics physical train traversal
- Station selection on a long track; station overlay orientation confirmed
- Wrench relocation onto a long track
- Wrench removal returning the item to the inventory
- Pickaxe mining drop and mining speed confirmed
- Station assembly remains unavailable, matching diagonal tracks

### Known limitations

- Curve-to-long-track sleeper phase is not fully matched to Create's curve sampling.
- Long tracks are fixed 2:1 static blocks, not arbitrary-angle Bezier anchors.

## 0.1.2 build

| | |
| --- | --- |
| Artifact | `create-oddities-0.1.2.jar` |
| Size | 122,290 bytes |
| SHA-256 | `5B8AF168F6FB0DCD7BF22146C1E3E0ADD0155ED919144321449EB0F6786DD770` |
| Built with | `build.ps1` against NeoForge 21.1.262 |
| Status | Build compiled; in-game verification pending |

### What changed

- Keys outside the typewriter's 68 bindable keys pass through while it is active.
- While F3 is held, the second key of a debug combo is passed through.
- Esc exits the typewriter; F11 toggles fullscreen.

### Manual checks

- [ ] F11 toggles fullscreen while typing, typewriter stays connected.
- [ ] F3+A / F3+B / F3+G open the corresponding debug views.
- [ ] F1 / F2 / F5 / F12 behave normally while typing.
- [ ] Esc exits the typewriter without opening the pause menu.
- [ ] A non-function shortcut (e.g. B) still does not open another mod's GUI.

## 1.0.0 build (legacy)

| | |
| --- | --- |
| Artifact | `create-every-key-a-gem-1.0.0.jar` |
| Size | 121,366 bytes |
| SHA-256 | `6456CB738E189EF2F8B58C898F74AC40FD4F2A4E4D020D2C52EF7199D90DB9DC` |
| JDK | OpenJDK 21.0.7 (Mojang `java-runtime-delta`) |
| Target | Minecraft 1.21.1, NeoForge 21.1.262, Mixin 0.8.7 |
| Build used for release | `build.ps1` |

> The Gradle/ModDevGradle build is configured in the repository, but this
> machine could not reach `maven.neoforged.net` (connection timeout), so it
> could not be used to produce the release jar. The PowerShell build compiles
> against the NeoForge jars already installed by the launcher and is the
> verified path.

## 1. Isolated mixin test

A separate game directory was launched with only:

- NeoForge 21.1.262
- `create-every-key-a-gem-1.0.0.jar`
- a test-only `simulated` stub mod (mod id `simulated`, version 1.3.2) providing
  `LinkedTypewriterInteractionHandler#getMode` and `#onKeyPress`

Launch flags included `-Dmixin.debug.verbose=true -Dmixin.debug.export=true`.

Evidence:

```
Create: Every Key a Gem 1.0.0 (every_key_a_gem)
Selecting config every_key_a_gem.mixins.json
Preparing every_key_a_gem.mixins.json (1)
Mixing KeyboardHandlerMixin from every_key_a_gem.mixins.json into net.minecraft.client.KeyboardHandler
```

The exported transformed class contained:

```
private void handler$zza000$every_key_a_gem$everykeyagem$captureTypewriterKeys(
    long, int, int, int, int, org.spongepowered.asm.mixin.injection.callback.CallbackInfo)
```

A standalone reflection test called `EveryKeyAGemClient.forwardToTypewriter(65, 30, 1, 0)`
against the stub and printed:

```
[stub] onKeyPress key=65 action=1
```

This verifies that `Class.forName`, `getMethod("getMode")` and
`getMethod("onKeyPress", int, int, int, int)` resolve and invoke correctly.

## 2. Real modpack test

The release jar was installed into:

```
<instance>\mods\create-every-key-a-gem-1.0.0.jar
```

The normal 70-mod instance was launched with `-Dmixin.debug.export=true`.

Evidence from `logs/latest.log`:

```
Create: Every Key a Gem 1.0.0 (every_key_a_gem)
Create Simulated 1.3.2 (simulated)
Create Aeronautics 1.3.2 (aeronautics_bundled)
...
mod/every_key_a_gem
```

The exported `KeyboardHandler.class` from the real instance contained:

```
private void handler$dan000$every_key_a_gem$everykeyagem$captureTypewriterKeys(
    long, int, int, int, int, org.spongepowered.asm.mixin.injection.callback.CallbackInfo)
```

The game reached the main menu without dependency, mixin or injection errors.

## Not automated

The actual in-world scenario (activate a typewriter, press a key that is also
another mod's shortcut, observe that no other screen opens) needs a human or a
scripted world. Please verify once after installing:

1. Activate the typewriter.
2. Press a mapped key that normally opens another mod's GUI.
3. Confirm the typewriter signal fires and the other GUI does not open.
4. Press `Esc` and confirm the typewriter exits normally.

