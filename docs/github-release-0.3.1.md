# Create Oddities 0.3.1

0.3.1 focuses on assisted track placement readability and long-distance track reliability, with no new registered blocks or items.

## Added

- Two-colour assisted track placement preview: aligned straight sections stay green, unaligned Bezier curves turn pink; invalid placement stays orange.
- Green-to-pink gradient over roughly two blocks at curve boundaries; zero-length endpoint caps are hidden.
- HUD showing the aligned-track count in the current preview, centred just above the "valid connection" action bar message.
- Temporary 3×3 chunk loading around the selected start point while placing a track. Released on placement, cancellation, switching away from the item, player leaving, or server stop.
- Client preview fallback using stored `ConnectingFrom` data when the start chunk is outside view distance.

## Fixed

- Long curves now render from the synced client track graph, making them visible from any point along the curve, including when both endpoint chunks are unloaded.
- Removed the 192-block endpoint view-distance seam and duplicate curve rendering.
- Xaero World Map train-map overlay now draws non-45 straight edges with their actual slope; 2:1 Long Train Track edges are no longer offset 45° lines.
- HUD aligned count no longer over-counts when the start chunk is unloaded on the client.

## Notes

- Requires Minecraft 1.21.1, NeoForge 21.1.228+, Create 6.0.10+.
- Create: Aeronautics / Simulated and Create: Crafts & Additions remain optional.
- Client-only visual changes; the start-chunk ticket is a transient server-side region ticket and is never saved as a forced chunk.
- 0.3.0 Long Train Track content is unchanged.

## SHA-256

`06452CE44BDDF5091C2FB8F885293252B327A5F8962E1776A972EAEC341FBE77`

## CurseForge

CurseForge Beta file ID: [10604695](https://www.curseforge.com/minecraft/mc-mods/create-oddities/files/10604695)
