# CPU multithreading audit (2026-12-27)

Base: `origin/main` at `18e9ded`. Target: M2 (4 performance + 4 efficiency cores), 16 GB.

**No valid benchmark was run.** Benchmarks were skipped on request, with another GPU/CPU load (Roblox) running.
No speedup is claimed. Profiled test runs exist but were taken under that load; see "Build spikes" below.

**The last code change is only partly checked** (in-flight cap lowered from 64 to 32, changed sections under the same
cap, bare sections requeued, region cache released each tick). It builds, and the flat-world comparison ran on it: 10
of 10,104 sections matched neither baseline run, 9 of them sections where the two baselines also disagree and 1 with
identical geometry but different colour or light data. The `meshThreads=0` run, the game tests and the build-count
measurement were not repeated.

## What changed

Section meshing runs on two `MetalRT mesher` threads, created once.

- Render thread: resolves block looks (names, models, textures), takes vanilla's `RenderSectionRegion` copy of the
  section and its neighbours, records which columns are loaded, and applies finished meshes. It never waits.
- Workers: face culling, geometry, light reads, light-source merging and the Rust quad split.
- Edits within 2 chunks are still meshed on the render thread in the same tick.
- At most 32 sections are in flight, except edits close by, which never wait. This is meant to keep about the pace
  `main` had, and is what limits fill speed, not the workers. A newer job for a section replaces the older one, whose result is dropped;
  so are results for sections that left range, unloaded, or belong to a reset scene.
- `-Dmetalrt.meshThreads=N` sets the worker count; `0` meshes on the render thread. **2 is a cautious guess,
  not a measured best:** it leaves performance cores for the game.

### Thread safety

| State | Rule |
|---|---|
| Block states | Workers read `PalettedContainer` copies made on the render thread |
| Sky and block light | Read from the live light engine, as vanilla's own section compiler does |
| `looks` | Concurrent map; written only by the render thread, replaced (not cleared) on reset |
| `meshes`, `bare`, `stale`, `versions`, `Cutout` cache, models | Render thread only |
| Loaded columns, plant detail, sky light flag | Captured into the job |
| Scratch block array | One per worker |
| JNI | `splitQuads` touches only its arguments; the profiler's `sample` takes a mutex |

## Verification

- Flat world filled with 2,500 seeded random boxes of the mesher's cases (fluids, glass, plants, fences, block
  entities, lights): all 10,104 section meshes (457 of them non-empty) matched a run of unchanged `origin/main`
  in positions, data, lamps and quad counts. A second baseline run differed from both in 11 sections, so runs have some noise of their own.
- `meshThreads=0`: the only differences (6 sections) were in sections that also differ between baseline runs.
- Seeded natural terrain was not usable for this: two baseline runs differed in 500 sections.
- `./gradlew runClientGameTest` passes.
- The comparison harness was temporary and is not committed.
- Not tested: playing with it, other mods' blocks, world or resource-pack switching under load.

## Candidates

Costs are from an earlier profile (`b0e9ab3`, 2026-12-25, not committed), some of it now out of date.
Ranking by benefit and effort is judgement.

| Rank | Workload | Earlier cost | Independent? | What stops or limits it | Decision |
|---|---|---|---|---|---|
| 1 | Section meshing (`SceneMesher.mesh`): geometry, face culling, lighting, per-block materials | 2.1-6.8 ms per tick on the render thread | Yes, per section | World access, solved by the region copy | **Done** |
| 2 | Scene upload (`SceneMesher.upload`, `setScene`): sort, table, buffer copies | 3-4 ms per upload | Copies yes, sort and order no | Mostly sorting and map work; the copies were about 0.7 ms of it | Left |
| 3 | Acceleration structure setup (`buildScene`) | 4-20 ms per build | Per-section descriptors could be | Driver calls; new geometry per upload is already capped (`NEW_QUADS`), light-only changes skip it | Left; measure first |
| 4 | Far terrain meshing (`FarScene.mesh`) | Not measured: unavailable in the test game | Yes, per tile | Thread safety of MetalRender's `FarStore` data is unknown | Left |
| 5 | Entity capture (`EntityShadows`) | 1.1 ms with 100 mobs | No | Runs Minecraft's entity renderers: render thread only | Unsafe |
| 6 | Block light selection (Rust `select_lamps`) | 0.3-0.9 ms with 1,000-3,000 sources | Scoring yes | Too small to pay for handing out; already partial selection, no allocation | Left |
| 7 | Quad split (Rust `split_quads`) | Not measured alone; one pass per section | Yes | Now runs on the mesh workers, so it is parallel per section | Done through rank 1 |
| 8 | Acoustic voxel grid | 0.3 ms per tick, off by default | Scan yes | World reads; small | Left |
| 9 | Fluids, weather, uniforms, distance limits | Small or not measured | No useful split | | Left |

There is no CPU ray preparation, BVH build or visibility culling to thread: rays and structure builds are GPU work.

### Rust and Rayon

Not added. Meshing, the one large job, has to call Minecraft's block and shape methods, so it is Java. The Rust
functions are single passes too small to split, and a second pool would compete with the mesh workers and the game.

## Build spikes

With the first cap of 64, meshing outran `main` and put more sections into each acceleration structure build
(`count.blasBuilt`, one run each, under load):

| Scenario | `main` | Threaded, cap 64 |
|---|---|---|
| Fill, p50 | 154-191 | 279-327 |
| Fill, worst frame interval | 207-468 ms | 562-773 ms |
| Moving, p95 | 147 | 232 |
| Block edits, p95 | 21 | 91 |

The cap of 32 is the response. One later run with the cap of 32 (uncontrolled load) had fill and static build counts around `main`'s level, though one
fill pass still peaked higher (450 against 364). Moving and block edits were not measured.

## Benchmarks still to run

With nothing else loading the machine, `origin/main` against this branch, with `meshThreads` 0, 1, 2, 3, 4, 6:
time to fill the scene, render-thread `cpu.mesher.tick`, p95 and p99 `frame.interval`, process and thread CPU,
allocation, scheduling delay, and `count.blasBuilt`. Hold the in-flight cap fixed across worker counts.

**Check first:** p95/p99 frame time and `blasBuilt`, as above.
Scene copies also cost the render thread something the old code did not pay. No average FPS gain is expected: the
earlier profile found the frame rate limited by the GPU.
