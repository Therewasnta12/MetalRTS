# Java and Swift to Rust/Blood: audit and result (2026-12-30)

> Written before the section store rewrite. Where this says nothing was migrated, or that the store is only a
> candidate, see "Section store" in [RUST.md](RUST.md): it has since been built, with no speedup shown.

Base: `origin/main` at `95b5114`. Target: M2, 16 GB.

**No migration was implemented, and no production code changed.** Current costs were measured for scene upload and
entity bookkeeping; far terrain could not be measured. No replacement was built or timed.

## How far to trust the numbers

One run, load average 4 to 110 around it (Roblox and a game session were open). Times are wall clock. Treat them
as sizes, not as comparisons; differences of 2x can be noise. Temporary timers were added in a throwaway worktree
and then removed.

## Audit

Classes: **J** stays Java, **R** could be Rust, **S** stays Swift, **M** belongs in Metal, **OK** already fine.
The only Blood candidates are the two kernels it already has.

| File / function | Class | Why |
|---|---|---|
| `SceneMesher.mesh`, `job`, `scan`, `Cubes.gather`, `lit`, `falls`, `drops`, `corner`, `height` | J | Read block states, shapes and light. Already on two worker threads |
| `SceneMesher.Mesh.of` quad split | OK | Already Rust (Blood optional) |
| Plain-cube meshing | OK | Already has a Blood version; Java is the default |
| `SceneMesher.face`, `strip`, `rounded`, `slope`, `sloped`, `bent`; `Round` | J | A few float operations per face, inside the Java loop; `Round` is shared with MetalRender's mesh |
| `SceneMesher.upload`, `put` | R, deferred | See below |
| `SceneMesher.offsets`, `refill` | J | Run on radius change or an empty queue |
| `FarScene.mesh`, `update`; `FarTerrain.surface` | R, unmeasured | Flat arrays apart from block names and colours |
| `EntityShadows.collect`, `capture`, `quads` | J | Runs Minecraft's entity renderers |
| `EntityShadows.remember` | R, rejected | 14-18% of an already small cost (0.04 of 0.28 ms; moving 0.08 of 0.44) |
| `Lamps.update` | OK | Block light selection already Rust; the rest reads entities |
| `Cutout.cut`, `leaf` | J | Cached once per model quad |
| `Fluids`, `Impact` | J | At most 16 live events; reads entities and the level |
| `Weather`, `Cinematic` | J | A few evaluations per frame; reads the level. 256 height lookups every 32 frames |
| `AcousticGrid.tick`, `publish` | J | World reads, then 16-wide bulk copies |
| `AcousticMaterials.voxel`, `classify` | J | Cached per block state |
| `Acoustics.apply`, `starting` | J | At most 48 sources; `starting` marches at most 400 steps per new sound; drives OpenAL |
| `MetalRT` uniforms | J | Under 1 KB per frame |
| Mixins, `Config`, `Materials`, screens, `Emergency` | J | Integration and settings |
| `settings.swift` | S | SwiftUI and FoundationModels. Its only compute is a search filter over the settings list |
| Rays, waves, denoising, acoustic tracing | M | Already on the GPU; acceleration structures are built by Metal |

No computation was found duplicated between Java and Swift.

## Measured CPU costs (median ms; p95 in brackets for upload and `buildScene`)

| Scene | upload total | choose + sort | pack | native copy | `buildScene` | entities (of it `remember`) |
|---|---|---|---|---|---|---|
| Terrain | 5.9 (8.4) | 2.4 | 2.7 | 0.7 | 3.9 (5.9) | 0.28 (0.04) |
| Terrain, half res | 14.2 (23.9) | 7.1 | 4.9 | 2.0 | 5.2 (6.4) | 0.25 (0.03) |
| Terrain, 2560x1600 | 17.5 (22.2) | 9.9 | 6.1 | 3.0 | 6.8 (9.6) | 0.26 (0.04) |
| Moving | 4.6 (7.4) | 1.6 | 2.1 | 0.7 | 12.8 (24.2) | 0.44 (0.08) |

## The one real candidate: a native section store

`upload` has a median of 4 to 18 ms but runs about 10 times in 120 frames: by these medians, roughly 0.5% of the
time in the terrain and moving scenes. It can cause a hitch; it cannot change average FPS.

A Rust kernel behind the current interface would probably not help, because the cost is walking and sorting Java
maps and copying into buffers. The change that could help is for Rust to own the section meshes, so Java passes
only keys, camera position and changed sections. That is a redesign of the scene path with its own lifetime and
threading rules. It was not built. A smaller first step is to sort precomputed primitive keys in Java.

`buildScene` is the larger cost while moving. It is Objective-C++ and Metal driver work, so it is outside a Java or
Swift migration, but it matters more than upload for hitches when moving.

## Not measured

- **Far terrain:** enabled in the benchmark (`farRt=1`), but `cpu.far` never recorded. The likely gate is
  `farBlocks()`, which returns 0 while `FarTerrain.available()` is false.
- **100 mobs:** summoned, but capture stayed at 0.06 ms, so they were not captured. An older profile measured
  1.1 ms with 100 mobs.

## Java, Rust and Blood kernels (`checkBlood -Pbench`, mean us)

| Workload | Java | Java, no allocations | Rust | Blood |
|---|---|---|---|---|
| Cube kernel, solid | 85.8 | 20.5 | 24.5 | 29.4 |
| Cube kernel, checkerboard | 267.7 | 110.9 | 63.0 | 85.4 |
| Cube kernel, terrain | 52.2 | 26.5 | 18.3 | 21.9 |
| Cube kernel, noise | 280.1 | 178.3 | 105.6 | 120.8 |
| Quad split, 1,000 quads | | | 3.6 | 3.3 |
| Quad split, 10,000 quads | | | 35.9 | 36.7 |

The cube kernel's "Rust" is the benchmark twin in `src/check/rust`, not a production path. Much of its lead over
"Java" goes away when the Java stops allocating. It is not promoted to production because an earlier in-game test
(not rerun here) got identical output over 19,288 sections and no measurably faster mesh path: gathering the data
dominates. Blood output matched, and a trap fell back to Rust. Rust stays the default; Blood stays opt-in. No Blood code was added.

## Requested metrics

| Metric | Original (Java) | Rust | Blood |
|---|---|---|---|
| Execution time | above | above; no new code | above |
| Allocation, cube kernel, bytes per call | 0 to 2,048,024 | 0 to 456 | 0 to 432 |
| Cube meshing, sections/s at 1/2/4/8 threads | 19.8k / 26.6k / 57.3k / 83.4k | not run | 47.8k / 92.4k / 176.7k / 234.6k |
| Memory use, CPU utilisation, FFI overhead | not measured | not measured | not measured |
| Average FPS, GPU time, chunk loading, frame consistency | no before/after: nothing changed | | |

## Multithreading, JNI and build

Unchanged. No Rayon: each Rust job is a single small pass, and a second pool would compete with the two mesher
workers. JNI is already one call per mesh or per frame.

## Checks run

- `./gradlew checkRust`: Rust output matches Java.
- `cargo test`: 2 passed.
- `./gradlew checkBlood -Pmetalrt.blood -Pbench`: passed.
- `BenchGameTest` with temporary timers: completed. The other game tests were not run.

## Left to do

1. Repeat the timings on an idle machine, with far terrain actually available and mobs actually captured.
2. If upload hitches matter, try primitive-key sorting first, then consider the native section store.
3. For average FPS, work on the GPU.
