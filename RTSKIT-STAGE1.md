# RTSKit Stage 1: audit and proposal (2026-12-28)

Audited: `origin/main` at `f57e03f`.
Sections 1 to 5 are the proposal as written before the work; sections 6 to 8 record what was done.

## 1. What exists

| Layer | Where | Role |
|---|---|---|
| Core (Fabric, world, settings) | `src/main/java/dev/metalrt` | Meshing, lamps, weather, fluids, acoustics, UI |
| Renderer seam | `siliconrtskit/`, `siliconrtskit.h` (PR #49) | Everything that touches MetalRender |
| CPU core | `src/main/rust` (159 lines) | `split_quads`, `select_lamps`; `checkRust` compares them with the Java originals |
| Metal bridge | `metalrt.mm` (1464 lines), `acoustics.mm` | Device objects, pipelines, resources, encoding |
| Shaders | `rt.metal`, `cinematic.metal`, `acoustics.metal`, `record.metal` | All compiled from source at run time |
| UI | `settings.swift` | Separate dylib, loaded only when the menu class is used |

**There is already a `SiliconRTSKit`.** It imports Minecraft and MetalRender classes, so keep it as the renderer adapter.
The native RTSKit core is a new file beside it.

### Loading and lifetime today

| Item | When created | Freed by Emergency Mode (`release`) |
|---|---|---|
| RT + cinematic library, all 37 compute pipelines | First ray-traced or sky frame, **synchronously on the render thread** (`setup`) | No, by design |
| Splash render pipelines (3) | First ray-traced frame, whether or not anything splashes (not timed) | No |
| Terrain pipeline (`record.metal`) | First use of exclusive lighting, compiled on the render thread | No |
| Acoustic library, 2 pipelines, buffers | First use of ray-traced audio | No |
| Mirror, motion, TAA, interpolation, shadow map, fog, roof, cloud textures | Only while their setting is on (`need`) | Yes |
| Core textures, bloom textures, 2x 512x512 wave textures + field (about 9 MB) | With every resize, used or not | Yes |
| Light cache `gCells` (10 MB) | `setup` | No |
| Shared quad index buffer (only grows) | First scene build | No |
| MetalFX reflection scaler and its full-size texture | When that quality is chosen | **No** (missing from `release`) |

On-demand texture allocation is therefore largely done already. Duplicate GPU resources were not found
in what was read; CPU copies of scene data sit next to the GPU buffers (`gPendingVerts`, `gPendingQuads`).

## 2. Measurements

Offline harness on this M2 16 GB, same shader source and language version, not inside Minecraft. One cold and one warm
run each, with the machine busy (load average about 6), so treat the figures as rough.

| Step | Cold (no Metal cache) | Warm |
|---|---|---|
| Library from source | 7469 ms | 3 ms |
| 37 pipelines from that library | 8668 ms | 10 ms |
| Library from a prebuilt `.metallib` (586 KB) | 1 ms | 1 ms |
| 37 pipelines from the `.metallib` | 9046 ms | 8 ms |
| Acoustics, 2 pipelines | 4 ms | 3 ms |

Memory across library and pipeline creation: Metal allocation +1.5 MB, process footprint +2 to +4 MB.

Costliest cold pipelines (ms): `reflectKernel` 3072, `traceKernel` 1918, `sunKernel` 897, `compositeKernel` 880,
`skyKernel` 250, `compositeLeanKernel` 203.

**Which of these a player needs.** From the dispatch conditions in `metalrt.mm` and the defaults in `Config.java`
(adaptive and graphics-tier presets can change them; not checked):

| Group | Kernels | Cold ms |
|---|---|---|
| Never dispatched at default settings in dry weather | `sun` 897, `roof` 184, `shadowMap` 147, `motion` 132, `precip` 85, `camera` 74, `interp` 42, `taa` 39, `guide` 23, `merge` 13 | about 1.6 s |
| Also skippable with Reflections off (on by default) | `reflect` 3072, `reflectBlur` 51, `reflectTemporal` 45, `reflectTiles` 27, `reflectClear` 14 | about 3.2 s |
| The rest | trace, composite (both variants), sky, fog, temporal, denoise and others | about 3.9 s |

**What this means**

- Cold start stall is the clear problem: about 16 s of compile on the render thread the first time (new install,
  shader update, OS update).
- Pipelines are not a meaningful memory cost (a few MB at most), so unloading them is not worth building.
  Scene, acceleration structure and texture memory is not yet measured.
- A prebuilt `.metallib` removes the 7.5 s library step. It does not remove pipeline compilation.
- On-demand compilation saves about 1.6 s cold at defaults and about 4.8 s with Reflections off. So: prewarm the
  enabled set in the background, and compile the rest when its setting or the weather first needs it.
- A `.metallib` built with `-mmacosx-version-min=26.0 -std=metal4.1` compiled, loaded and made all 37 pipelines
  (9.9 s cold, one run).

**Not measured:** in-game memory, frame time, resource create/destroy cost, Rust function time. `METALRT_PROFILE=1`
already reports `mem.metal.MB` and CPU samples for an in-game baseline.

## 3. Blood

Read from blood-lang.org and the `anomalyco/blood` docs. Nothing was installed or run.

- Early pre-alpha, no compatibility promise before 1.0, "known gaps" in the ownership checker. v0.0.25 is the latest
  of five releases in five days.
- macOS 15+ on Apple Silicon is supported. This project targets macOS 26, so that fits.
- C ABI: `@export` functions, `--emit staticlib` plus `--emit-header`. It could link into `libmetalrt.dylib` as the
  Rust library does. No Rust or JVM interop is documented.
- A trapping export returns 0 and sets `blood_last_trap_code()`. Every call would need that check.
- **Unknown:** thread attach rules (`blood_thread_enter`/`leave`), signal handlers and behaviour inside a JVM. The quad
  split runs on mesh worker threads, so this must be settled by experiment first.
- Docs: <https://github.com/anomalyco/blood/blob/dev/docs/guide/ffi.md>

**Recommendation:** one experiment only, later. Port `split_quads`, build it behind an off-by-default Gradle property,
check it with `checkRust`, time both on the same input. Do not expect a gain: both Rust functions are small single passes.
Rust stays the default. Resource-management logic lives next to Metal objects and gains nothing from another language.

## 4. Proposed architecture

```
MetalRender  <-- SiliconRTSKit.java + siliconrtskit.h   (only code that knows the renderer)
                        |
MetalRT core  --------> RTSKit native: library, pipeline cache, resource lifetime (new)
(Java, Fabric)          (Objective-C++, no Minecraft types)
                        CPU work: Rust (Blood: experiment only)
```

| Belongs in RTSKit | Stays outside |
|---|---|
| Library loading, pipeline cache (get or create by name, background prewarm) | Settings, Emergency Mode policy, world reading, meshing |
| Resource lifetime: `need`, `release`, frames in flight | Pass order and encoding (stays in `metalrt.mm`) |
| Allocation and timing counters | Weather, fluids, acoustic game logic |

Ownership rules:

1. RTSKit owns what it creates. MetalRender's device, queue and textures are borrowed, never freed or cached past a frame.
2. A resource is dropped only once the frame event shows the GPU is past it, as `release` does now.
3. Pipelines live for the whole game.
4. All calls on the render thread, except background pipeline compilation, which publishes a finished set.

No new module system, registry or Java API is needed. In practice this is one new native file that takes over `setup`,
`need` and `release` from `metalrt.mm`.

## 5. Order of work

0. Record an in-game baseline with `METALRT_PROFILE=1` (memory, first-frame stall, frame time).
1. Ship a prebuilt `.metallib` for the RT, cinematic and acoustic shaders. Saves about 7.5 s cold. `record.metal`
   stays source-compiled: it is joined at run time with headers from MetalRender's jar.
2. Compile the enabled pipelines in the background from startup, the rest on first need; ray tracing switches on
   when the enabled set is ready.
3. Move cache and lifetime code into the RTSKit file, with a lifecycle test like `testAcoustics`.
4. Free the MetalFX scaler in `release` (also reset `makeScaler`'s `tried`, or it is never remade).
5. Investigate Metal 4 pipeline archives to cut the remaining 9 s. Not verified.
6. Blood experiment.

Keep `AGENTS.md`'s rule: MetalRender stays the only backend.

## 6. Stages 2 and 3: what was built

- `src/main/native/rtskit.h`: pipeline cache with no Minecraft, renderer or JNI types. Compiles on Metal's threads, each
  name once; `want` and `get` never wait. `./gradlew testRtskit` covers it.
- The ray tracing and sky shaders ship as `metalrt.metallib`. `record.metal` and `acoustics.metal` still compile from source.
- Startup builds the kernels every frame uses. Reflections, sun, shadow map, rain and wet surfaces, motion/TAA/
  interpolation, camera effects and the MetalFX denoiser are built when first asked for. Until then that effect is off.
- Ray tracing switches on when the startup set is ready, so vanilla rendering shows until then.
- Splash pipelines are built at the first splash (still on the render thread; they are small and were not timed).
- `release` now frees the MetalFX scaler.

Skipped on purpose: unloading pipelines (a few MB), and moving `need`/`release` out of `metalrt.mm` (they are tied to its
textures). Terrain pipeline (`record.metal`) still compiles on the render thread.

## 7. Stage 4: Blood

`experiments/blood/` ports `split_quads` with blood 0.0.25. Nothing in the mod or the Gradle build uses it.
Run with `BLOOD=/path/to/blood experiments/blood/run.sh`.

- Output was bit identical to Rust on 2000 random inputs (0 to 300 quads).
- An out of bounds write trapped, returned 0 and set the trap code. No signal handler was installed for SEGV, BUS,
  ILL, TRAP, FPE or ABRT. 8 threads it did not create called it 4000 times without `blood_thread_enter`.
  All from a C++ harness, **not inside a JVM**. The harness has since been ported to Rust (`bench.rs`), with the same checks.
- Median time on an M2, interleaved runs, machine loaded (load average about 5):

| Quads | Rust | Blood |
|---|---|---|
| 1,000 | 3.3 us | 3.5 us |
| 10,000 | 36.8 us | 38.0 us |
| 100,000 | 366 us | 379 us |

- Copying element by element made Blood 1.5x slower; `std.slice.copy_from` closed the gap.
- Friction: the build failed until `BLOOD_CC` pointed at Apple clang (a Homebrew LLVM was picked up), it caches in
  `~/.cache/blood` unless redirected, and it refuses a cache inside the repository.

**Verdict:** it works for this shape of function, with no speed gain. Keep Rust. Not worth a second toolchain while
Blood is pre-alpha.

## 8. Stage 5: validation

- `./gradlew build testRtskit checkRust testAcoustics testCinematic`: passed.
- `./gradlew runClientGameTest`: passed (warm run). Looked at: reflections on and off, rain, shadow view, moved
  anti-aliased shot. Not every screenshot was reviewed.
- Startup pipelines ready: 7.9 s on the first run, off the render thread; 11 ms warm. One run each.
- Emergency Mode footprint in the game test: 2475 to 2475 MB, then 2994 to 2951 MB. Not yet compared with `main`.
- **Not measured:** frame time, in-game memory against `main`, resource create and destroy cost.
