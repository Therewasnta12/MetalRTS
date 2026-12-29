# MetalRT CPU profile (2026-12-25)

Code measured: `origin/main` at `b0e9ab3`, in an instrumented throwaway copy. No renderer source was changed.
Machine: M2 (4 performance + 4 efficiency cores), 16 GB. Scene: seeded terrain, 1708x960, 8 chunks, VSync off, quarter-resolution rays unless stated.

## Answer

**The GPU does not wait for the CPU. Rewriting CPU code, in any language, will not raise average FPS when standing still.**

| Extra CPU work added to every frame | Frame time, quarter res | Frame time, half res |
|---|---|---|
| 0 ms | 41.3 ms | 79.5 ms |
| 3 ms | 40.5 | 76.2 |
| 6 ms | 40.6 | 81.4 |
| 10 ms | 40.1 | 81.4 |
| 15 ms | 40.0 | 80.7 |
| 25 ms | 40.5 | 81.1 |

25 ms of wasted CPU time per frame changed nothing beyond noise. (The noise is real: the half resolution scene measured 70.9 ms in another row at the same settings.)

- The render thread is busy 15% of a static frame (6.1 of 40 ms). In a separate stack sample, 80% of its time was a wait for the GPU inside MetalRender (`nCtxBegin`, `nTerrainPrepare`).
- Every static frame was submitted before the GPU had finished the previous one, by 34 ms at the median. While moving it was 98-99% of frames, and during constant block edits 95%.
- GPU load averaged 99-100% in every timing row, even with ray tracing off.

What CPU-side work *can* improve is **stutter while moving** and **how fast new chunks enter the ray traced scene**.

## Where a frame goes

| Scenario | FPS | Frame mean / p99 | MetalRT GPU passes | Render thread CPU | of which MetalRT |
|---|---|---|---|---|---|
| Static | 25.0 | 40.0 / 52.9 ms | 26.3 ms | 6.1 ms | 3.2 ms |
| Static, half res | 14.1 | 70.9 / 84.7 | 57.3 | 8.9 | not split |
| Moving, 8 blocks/s | 19.8 | 50.4 / 122.8 | 33.5 | 12.6 | 7.3 |
| Block edits | 21.3 | 46.9 / 173.6 | 29.1 | 8.3 | 4.9 |
| 100 mobs | 22.6 | 44.3 / 50.4 | 28.9 | 6.9 | 3.5 |
| 3,000 light sources | 21.4 | 46.8 / 53.9 | 31.7 | 7.3 | 2.7 |
| Moving, 16 chunks | 19.0 | 52.7 / 138.8 | 34.8 | 12.8 | 9.4 |
| Lightest ray tracing settings | 43.3 | 23.1 / 36.0 | 9.5 | 4.1 | not split |
| Ray tracing off | 75.9 | 13.1 / 16.6 | 0 | 2.4 | 0 |

About 13-14 ms of each static frame is GPU time outside MetalRT's passes. That matches the 13.1 ms frame with ray tracing off, so it is most likely MetalRender's own drawing.

## Ranked findings

Gains are **estimates**, not measurements, unless marked otherwise.

### 1. Stutter while moving: acceleration structure builds are the main suspect (NOT PROVEN)
- **For:** all 41 frames longer than 1.5x the median, over three moving runs, came within 4 frames of a scene build. By chance it would be 34-38%. Those spikes took 5-7% of total time.
- **Against:** in the block edit run the two worst frames (178 and 174 ms) followed no build. New chunks also make MetalRender build and upload its own geometry at the same moment, so the timing match alone proves nothing.
- **Type:** synchronization-bound, not CPU-bound. The 186 ms worst frame used only 18 ms of CPU. Builds spanned 49 ms on the GPU on average, including time shared with other GPU work.
- **Already efficient?** Unchanged sections are reused, but nothing limits builds per frame.
- **Possible fix:** limit builds per frame, nearest sections first, keeping the old structure until the new one is ready.
- **Estimate:** none until a control run separates MetalRT's share from MetalRender's.

### 2. Section meshing runs on the render thread inside a time budget
- **Cost:** 2.1 ms per tick static, 4.8 moving, 6.8 moving at 16 chunks (28 ms worst). About 420-440 us per non-empty section in real frames, 240 us in a continuous benchmark.
- **Consequence:** the budget is the limit, not the algorithm. Filling an 8-chunk scene took about 8 s. One thread working continuously could mesh those 2,215 sections in 0.5 s. While moving, 262-764 changed sections were still waiting when the runs ended.
- **Type:** CPU-bound (IPC 3.8-4.9; a memory-bound loop measured 0.01).
- **Already efficient?** No, but the gap is modest (tests below).
- **Fix:** Java worker threads, handing finished meshes to the render thread. Measured throughput: 1 thread 4,350 sections/s, 2: 7,727, 4: 11,886, 8: 14,479.
- **Estimate:** meshing for the first fill from 8 s to about 1 s (uploads and structure builds would then set the pace), 2-5 ms less render thread work per tick. No average FPS gain.
- **Order matters:** do this after finding 1. Faster meshing alone would send more builds per frame and make the spikes worse.

### 3. `buildScene` rebuilds everything for any change
- **Cost:** 4.2 ms per build static, 14.2 moving (28 max), 19.5 moving at 16 chunks (48 max).
- **Evidence:** even static scenes rebuild: from twice a second in the first run to once in 5 s later. One such upload carried about 500 changed quads out of 1 million. Each one recreates about 2,200 instances, the top-level structure, the residency set and an 8.4 MB buffer.
- **Type:** CPU-bound, in object setup and driver calls (IPC 2.8-3.6).
- **Fix:** when only light or colour changed, send a new data buffer and keep the structures (frames in flight still read the old buffer). Some uploads had no changed geometry, so these cases exist, but their share was not measured.
- **Estimate:** 4 ms to under 1 ms for those updates. Smoother frames, no average FPS gain. Build frames ran 49 ms, but the next ran 33 ms, so the average hardly moves.

### 4. Upload resends all material data
- **Cost:** 3.1-3.8 ms per upload. The 8.4 MB is copied three times: Java buffer, native vector, Metal buffer.
- **Type:** mixed. At the measured 31-40 GB/s, three copies take only about 0.7 ms. The rest is sorting and map work (IPC 2.2).
- **Estimate:** 1-2 ms per upload saved by writing straight into a reused shared Metal buffer.

### 5. Entity capture and rebuild
- **Cost with 100 mobs:** 1.1 ms capture plus 0.45 ms native build, every frame. With almost none: 0.08 ms.
- **Type:** CPU-bound (IPC 3.1).
- **Note:** it is a full rebuild each frame; there is no refit. Build time on the GPU spanned 3.5 ms on average.
- **Estimate:** up to 0.3 ms CPU from reusing index and scratch buffers. Refit could save GPU time; not tested.

### 6. Lights
- 0.29 ms per frame with 1,000 sources, 0.89 ms with 3,000. The full list is copied and sorted every frame to keep at most 256.
- **Type:** CPU-bound (IPC 2.8). **Estimate:** 0.2-0.7 ms by sorting only after moving a few blocks. Low priority.

### 7. Not worth touching
| Area | Measured | Verdict |
|---|---|---|
| Garbage collection | 53 ms over 11 s moving, 76 ms over 6 s of block edits; longest single pause 6.8 ms, seen in the JFR run only | Minor. MetalRT makes about 1.6 MB per frame moving, roughly 65% of the render thread's total |
| Reflection into MetalRender | about 0.05 ms per frame | Caching it would be tidy, not faster |
| Java-to-native calls | a handful per frame, already batched | Efficient |
| `cpu.encode` | 0.2-0.3 ms | Efficient |
| Waits inside MetalRT's own code | 0.02 ms at most | None; the waiting happens in MetalRender |
| Ray traced audio grid (off by default) | 0.3 ms per tick, 2.8 max | Fine |

## Requested areas that do not exist
- **Visibility culling:** only distance. For ray tracing that is right, because off-screen blocks still cast shadows and reflections.
- **BVH refitting:** none, for terrain or entities.
- **MetalRT worker threads:** none for graphics. All of it runs on the render thread, while no thread averaged more than 0.2 cores in the moving and static recording.

## Java, C++ or Rust?

Meshing is the only algorithm worth comparing. The same geometry kernel was run on 2,496 real sections. All three gave the same quad count and checksum.

| Step | Time per section |
|---|---|
| Current mesher, complete (benchmark loop) | about 240 us |
| Handing blocks and light over in bulk (always Java) | 41 us |
| Kernel in Java | 70 us |
| Kernel in C++ | 31 us |
| Kernel in Rust | 132-149 us, **not a fair result** |

- Most of the possible gain is from reading blocks and light in bulk, not from the language: about 240 to 110 us staying in Java, 70 us with C++. The kernel leaves out light source collection and light unpacking, so real gains are smaller. The bulk handover also skips neighbouring sections' edge blocks, so these totals are lower bounds.
- Rust and C++ share a compiler backend and should be close. My Rust port was 4x slower for a reason I did not find; two rewrites and different compiler flags did not change it. Read it as "no advantage shown", not "Rust is slow".
- **Recommendation: no Rust, and no C++ port.** The project already has Objective-C++, so Rust would add a second toolchain for a cost that is not limiting frame rate. Use Java worker threads first.

Small Java changes, measured in the game (median of 4 rounds, noisy):

| Change | Per section |
|---|---|
| Unchanged | 243 us |
| Skip the map lookup when the block repeats | 232 us |
| No small arrays per face | 232 us |
| Skip fully buried blocks early | 185 us |
| All three | 174 us (-28%) |

JFR blamed 58% of meshing on `IdentityHashMap.get`. Skipping the lookup for repeated blocks saved about 5%, so that share is not confirmed. (How many lookups the test skipped was not counted.)

## Suggested order
1. Settle finding 1 with a control run, then limit structure builds per frame if it holds.
2. Skip structure rebuilds for light-only changes (finding 3).
3. Move meshing to Java worker threads, with the early skip for buried blocks (finding 2).
4. For higher average FPS, work on the GPU: at half resolution MetalRT's passes take 57 of 71 ms.

## Limits of this data
- One run per scenario. Other apps were open (load average 7-10 during the language tests), so differences under about 10% are not reliable. No thermal warning, and the static scene ran at 25.0 FPS at both start and end.
- Settings were the project's benchmark preset, heavier than the defaults.
- Far terrain was not available in the test game: **not measured**. The fast flight run lost its scene when chunks loaded too slowly, so it is left out.
- Only the grid part of ray traced audio was timed.
- IPC separates CPU-bound from memory-bound code but does not show cache misses directly.
