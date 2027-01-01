# Full-frame MetalFX upscaling

Settings > Optimization > **Upscaling** (Native resolution / MetalFX Spatial) and **Internal resolution** (50–100 %, default 67).
Frame interpolation is a separate setting, as before.

## Why MetalRTS does its own

MetalRender has a resolution scale with MetalFX, but only on its offscreen path. In backend mode, which MetalRTS
requires, `g_externalMode` switches it off.

## Frame order

1. `GameRenderer.renderLevel` starts: `mainRenderTarget()` returns the internal-resolution target.
2. Sky, terrain, entities, translucents, particles, clouds.
3. RT composite, motion vectors, anti-aliasing, splashes, rain, camera effects, all at internal resolution.
4. `LevelRenderer.render` returns: MetalFX Spatial scales into the window's target.
5. Hand (with lamp light), crosshair, entity outlines, post effects, GUI, all at window resolution.
6. Before present: the in-between frame, at window resolution. The "world" it compares against is the scaler's
   output, so hand and HUD are still told apart; motion and depth are read at internal resolution.

The world's depth is not upscaled: none of vanilla's post effect files takes depth as an input. A resource pack whose
post effect does would see only the hand's.

## Fallbacks

Native resolution is used when ray tracing is off or in Emergency Mode, at 100 %, before the first ray traced frame,
or when no scaler can be made. F3 says which. Reflection quality "MetalFX" traces like "Low" while the full frame is
upscaled, so reflections are not scaled twice.

## MetalFX Temporal: not offered

The API (`MTL4FXTemporalScaler`, macOS 26) is there, and so are depth, camera and entity motion, a jittered
projection and a camera-cut flag. Missing:

- motion vectors or a reactive mask for particles, translucents, rain, snow and splashes;
- a colour input before tonemapping, with exposure (the composite writes a finished picture, and splashes, rain and
  camera effects would have to move after the scaler);
- a jitter sequence sized to the scale (today: 8 phases, only with anti-aliasing set to TAA);
- motion vectors when ray tracing is off.

Spatial keeps no history, so there is nothing to reset.

## Limitations

- MetalFX writes alpha 1. Whether anything reads the window's alpha after the level was not checked.
- Depth of field, grain and bloom are made at internal resolution, then scaled with the picture.
- Line widths that follow the window size (block outline) may look thicker.
- "Ray resolution" is a fraction of the internal resolution. With "Lower ray resolution in large windows" on, the
  size test uses the internal resolution too, so in large windows the ray count may not drop at all.
- Spatial scaling works best on an anti-aliased picture; keep anti-aliasing on.

## Checked in game

`UpscaleGameTest` passed with the Metal validation layer on: 67% and 50%, ray tracing off and on, Emergency Mode and
back, a window resize, interpolation (in-between frames were made) and a second world. The HUD stayed sharp.

```
METALRT_UPSCALE=1 MTL_DEBUG_LAYER=1 MTL_DEBUG_LAYER_ERROR_MODE=nslog ./gradlew runClientGameTest
```

The log-only error mode is needed because MetalRender 2.1.1 calls `didModifyRange` on a shared buffer, which
otherwise aborts the game under validation. That was the only validation error logged.

Upscaled pictures show a few isolated bright pixels on flat ground, such as one near the horizon in the test scene.
It is already in the internal image before MetalFX, so the scaler does not create it. Native shots at the same view
did not have that one; the likely cause, not proven, is a pinhole between terrain faces that depends on where pixel
centres fall. Edges such as the pool rim look as jagged as in a native picture of the internal size.

## Not checked

Motion quality (rapid turns in motion, the look of in-between frames), particles, rain, light from a held lamp,
the F3 line and frame rate.

## Changed files

`metalrt.mm`, `rt.metal` (interpolation reads smaller motion), `MetalRT.java`, `Native.java`, `Config.java`,
`mixin/GameRendererMixin.java`, `README.md` (link), `UPSCALING.md`.
Test: `UpscaleGameTest.java`, listed in the gametest `fabric.mod.json`.
