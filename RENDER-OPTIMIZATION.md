# Six rendering optimizations: what exists, what was added, what was measured (2026-12-29)

Base: `origin/main` at `458ff3c`. Machine: M2, 16 GB. Window 1708x960, 8 chunks, VSync off, seed 8675309, `renderScale=1`
unless stated. Heavy bench preset (`BenchGameTest.BASE`) except the "defaults" row.

## Result

One change was worth making: a **light grid** (object culling for lamps), on by default, setting "Light grid".
The other five either already exist, do not fit a renderer that only holds the ray scene, or have no measured case yet.

MetalRTS rasterizes no terrain: MetalRender draws and culls what the camera sees. MetalRTS keeps the scene that rays
hit, where off-screen blocks still cast shadows and show in reflections, so it must not be culled by the camera.

## Light grid

`lampLight` looked at every listed lamp (up to 256) at every point it lit. Now Rust (`metalrt_lamp_grid`) marks, for
16^3 cells of 8 blocks around the camera, which lamps reach each cell, and the shader visits only those, in the same
order, so it draws the same random numbers. Points outside the grid look at every lamp. It is used by primary,
reflection and cached bounce light alike, and does not depend on where the camera looks.

Files: `src/main/rust/src/lib.rs` (grid and its test), `rt.metal` (`lampLight`), `metalrt.mm` (builds the buffer),
`Config.java`, `Lamps.java`, `Native.java` (toggle), `BenchGameTest.java` (`lampgrid` scene). No public API change.

Two 8 s runs each, in the order off, on, on, off; scene: about 270 sea lanterns. Median GPU ms of `traceKernel`
and median frame ms:

| Scene | traceKernel off | on | frame off | on |
|---|---|---|---|---|
| day, 16 lamps | 18.64 | 18.44 | 64.0 | 63.8 |
| day, 64 lamps (default) | 20.74 | 20.08 | 65.9 | 65.4 |
| day, 256 lamps | 25.54 | 23.15 | 70.4 | 67.8 |
| night, 16 lamps | 21.70 | 21.40 | 66.1 | 65.6 |
| night, 64 lamps | 23.82 | 23.19 | 68.1 | 67.7 |
| night, 256 lamps | 28.77 | 26.33 | 72.9 | 70.4 |
| 100 cows, 64 lamps | 25.02 | 24.30 | 69.6 | 69.0 |

- At the default limit of 64 the gain is under 1% of the frame. At 256 it is about 3.5%.
- CPU: 0.04-0.09 ms a frame at 16-64 lamps, 0.26 ms at 256. GPU memory: a 136 KB buffer a frame.
- `reflectKernel` did not change beyond noise.
- Pictures: the mean pixel difference off-to-on was 0.48-0.86 of 255, against 0.52-1.09 between two runs with it off.
  In one of the seven scenes (day, 16 lamps) off-to-on was the larger (0.77 against 0.60); side by side they look the same.
- A Rust test checks that no lamp in range of a point is missing from its cell. `./gradlew checkRust testRtskit
  testCinematic` pass.

Run it again: `METALRT_PROFILE=1 METALRT_BENCH=lampgrid ./gradlew runClientGameTest` (add `METALRT_SHOTS=1` for pictures).

## The six

| # | Already there | Added | Not done, and why |
|---|---|---|---|
| 1 Frustum culling | MetalRender's terrain culling; glass boxes projected to the screen (`glassOnScreen`) | nothing | Camera culling of the ray scene would lose off-screen shadows and reflections. |
| 2 Object culling | distance limits, per-kind ray masks, empty sections left out, 48-block entity range, nearest-lamp selection | light grid | Mobs shadow both sun and lamp light, so they cannot be culled by view. |
| 3 Batching | one encoder for all section builds, unchanged structures reused, cap on new geometry per upload, light-only changes skip the rebuild | nothing | Reusing the entity buffers: with 100 cows the whole CPU entity pass is 1.4 ms of a 69 ms frame. Not tested on its own. |
| 4 LOD | plants and dark cave faces dropped past 8 chunks, far-terrain stand-in, cheaper shading for distant ground | nothing | Merging faces needs matching light and colour; its gain is unmeasured. Distance 4 instead of 8 chunks saves 11 ms, but that removes scenery, so it says little about simplifying it. |
| 5 Occlusion culling | rays stop at the first hit | nothing | Only the glass search could use it, for glass hidden behind walls. Not measured. |
| 6 Light baking | world-space light cache (`Cell`), block light stored per quad, settled light measured less often | nothing | The cache already is selective baking with invalidation. |

## Baseline, before the change

The unchanged build passed `runClientGameTest` (first in-game run since the SiliconRTSKit split).

| Scene | frame ms (median / p95) | traceKernel | reflectKernel | Metal memory |
|---|---|---|---|---|
| terrain, defaults, default window scale | 42.3 / 47.0 | 6.6 | 5.1 | 1.44 GB |
| terrain, heavy preset | 77.5 / 106.6 | 28.2 | 14.6 | 1.53 GB |
| flying, heavy preset | 77.7 / 90.8 | 29.4 | 13.6 | 1.54 GB |

About 2,500 instanced structures. CPU passes are each under 1 ms a frame when standing still; scene uploads
(`cpu.mesher.upload` 2-5 ms, `cpu.buildScene` 3-7 ms) happen only on change.

## Limits

- One machine, one seed, one session. Differences under about 1 ms of frame time are near the noise.
- The light grid was not measured with the default preset, in caves, or while flying.
- Not played by hand.

## Worth looking at next

- Flying: `accel.build` reaches 22 ms at p95 with up to 114 structures in one upload. A per-frame build budget could
  cut that stutter. Not tried here.
- The trace and reflection shaders remain most of the frame.
