# Six rendering optimizations: what exists, what was added, what was measured (2026-12-29)

Base: `origin/main` at `458ff3c`. Machine: M2, 16 GB. Window 1708x960, 8 chunks, VSync off, seed 8675309, `renderScale=1`
unless stated. Heavy bench preset (`BenchGameTest.BASE`) except the "defaults" row.

## Removed after a reported GPU regression (2026-12-29)

A GPU delay of about 70 ms was reported after these changes. The cause was **not measured**. As a precaution the light
grid, hidden-glass skip and face merging were removed, and every GPU path (`rt.metal`, `metalrt.mm`, `lib.rs`) is as it
was before pull request 54. Their code is in commit `01481c7`. "Smaller scene uploads", "Load what you see first" and
the settings tabs remain. The text below describes the state before this removal.

## Result

Each idea that fits now has a toggle in the new **Optimization** settings tab. **All new toggles are off and none of
their effects is measured in the final code.** The sections after the table record the earlier audit and measurements.

| Setting | For | What it does | State |
|---|---|---|---|
| Smaller scene uploads | batching | halves the per-upload quad cap | builds; effect unmeasured |
| Load what you see first | frustum | view order within one chunk ring; removes nothing | builds; effect unmeasured |
| Light grid | object culling | per-cell lamp lists; plain loop when off | builds; see measurements below for the first version |
| Skip hidden glass | occlusion | no glass search in tiles where every pane is farther than everything seen | builds; effect unmeasured; a gap thinner than a trace pixel could miss glass |
| Merge faraway faces | LOD | joins identical block faces beyond 8 chunks (Rust, unit tested) | builds; effect unmeasured, pictures unchecked |
| Rest settled light | light baking | existed already, moved to this tab | unchanged |

No shader change was needed for merging: ray-traced faces have one colour and material and no texture coordinates.
`build`, `checkRust`, `testRtskit`, `testCinematic` and `cargo test` passed. The new toggles were not run in game.

MetalRTS rasterizes no terrain: MetalRender draws and culls what the camera sees. MetalRTS keeps the scene that rays
hit, where off-screen blocks still cast shadows and show in reflections, so it must not be culled by the camera.

## Light grid, first version (measured)

Rust marked, for 16^3 cells of 8 blocks around the camera, which lamps reach each cell, and `lampLight` visited only
those. Timed in one run against `main`'s shader, taking turns every 24 frames (`METALRT_AB`). `traceKernel` median GPU
ms, scene of about 270 sea lanterns, half resolution:

| Lamps | main | grid on | main (second run) | grid off |
|---|---|---|---|---|
| 16 | 17.81 | 18.08 | 19.39 | 19.88 |
| 64 (default) | 19.80 | 19.91 | 21.39 | 22.11 |
| 256 | 24.10 | 22.85 | 26.25 | 27.58 |

It only pays at 256 lamps (-1.25 ms of about 52 ms GPU time), gains nothing at the default limit, and the new loop costs
0.5-1.3 ms when switched off. With default settings and no lamps it made no difference.

An earlier comparison of grid on against grid off suggested twice the gain. That was wrong: both sides ran the new loop.

The version in the tree differs: with the setting off it runs a plain loop again. That has not been re-measured.

## The audit, before these toggles

| # | Already there | Added | Not done, and why |
|---|---|---|---|
| 1 Frustum culling | MetalRender's terrain culling; glass boxes projected to the screen (`glassOnScreen`) | nothing | Camera culling of the ray scene would lose off-screen shadows and reflections. |
| 2 Object culling | distance limits, per-kind ray masks, empty sections left out, 48-block entity range, nearest-lamp selection | nothing (light grid dropped) | Mobs shadow both sun and lamp light, so they cannot be culled by view. |
| 3 Batching | one encoder for all section builds, unchanged structures reused, cap on new geometry per upload, light-only changes skip the rebuild | nothing | Reusing the entity buffers: with 100 cows the whole CPU entity pass is 1.4 ms of a 69 ms frame. Not tested on its own. |
| 4 LOD | plants and dark cave faces dropped past 8 chunks, far-terrain stand-in, cheaper shading for distant ground | nothing | Merging faces: at most 47% fewer (see below); not prototyped. Distance 4 instead of 8 chunks saves 11 ms, but that removes scenery, so it says little about simplifying it. |
| 5 Occlusion culling | rays stop at the first hit | nothing | Only the glass search could use it, for glass hidden behind walls. Not measured. |
| 6 Light baking | world-space light cache (`Cell`), block light stored per quad, settled light measured less often | nothing | The cache already is selective baking with invalidation. |

## LOD: how much could merge

Counting groups of edge-touching, same-plane faces with identical data words over 18,000 section meshes built during a
bench run: 6.32 M faces fell into 3.35 M groups. Merging could remove **at most 47%** of faces; rectangles-only merging
would remove fewer, and whether fewer faces would make rays faster
here was not measured. The counter was temporary. "Merge faraway faces" now does the merging beyond 8 chunks.

## Baseline

The build of `origin/main` passed `runClientGameTest`.

| Scene | frame ms (median / p95) | traceKernel | reflectKernel | Metal memory |
|---|---|---|---|---|
| terrain, defaults, default window scale | 42.3 / 47.0 | 6.6 | 5.1 | 1.44 GB |
| terrain, heavy preset | 77.5 / 106.6 | 28.2 | 14.6 | 1.53 GB |
| flying, heavy preset | 77.7 / 90.8 | 29.4 | 13.6 | 1.54 GB |

About 2,500 instanced structures. CPU passes are each under 1 ms a frame when standing still; scene uploads
(`cpu.mesher.upload` 2-5 ms, `cpu.buildScene` 3-7 ms) happen only on change.

## Limits

- One machine, one seed. Differences under about 1 ms are near the noise.
- Occlusion (cost of the glass search ray) and the flying upload cap (`NEW_QUADS` at 150k, 75k, 50k) runs were stopped
  before producing results.
- Draw and dispatch counts were not recorded; the profiler does not report them.
- Not played by hand.

## Worth looking at next

- Flying: `accel.build` reaches 22 ms at p95 with up to 114 structures in one upload. `SceneMesher.NEW_QUADS` already caps one upload at 150k quads;
  a lower cap might cut that stutter. Not measured.
- A face-merging prototype behind a toggle, measured at 16 chunks.
- The trace and reflection shaders remain most of the frame.
