# Duo Mode jank / flash analysis — 2026-12-02

Build: 3.6.1-local (org.duofold.live.test, github debug), Galaxy Z Fold 8 (SM-F971B), Android 17.
Trace: 25 s Perfetto system trace (sched, gfx/view/wm/input atrace, SurfaceFlinger frametimeline),
3 fold + 3 unfold in Duo Mode with Folio (com.mccal.folio.dev) as Home. File (not in repo):
`%TEMP%\dfl-perfetto\fold_jank2.pftrace`. Evidence tags: [SQL] = trace query, [INFERRED], [GAP].

## Findings

1. **Display power switch (system, not fixable by the app).** Every fold/unfold runs
   `setPowerMode(ON/OFF)` in SurfaceFlinger for 133–171 ms (t=4.66, 9.30, 10.54, 15.78, 17.42,
   22.33, 23.54 s) [SQL]. In the same windows SurfaceFlinger's `composite` takes 132–160 ms, blocked in
   `HwcPresentOrValidateDisplay` / `presentFrameAndReleaseLayers` [SQL]. No frame can reach any screen
   during that time. The 112 ms and 150 ms gaps at the start of the animation layers
   (`DrawLayer: DuoB8MovingAppPixels`, t=4.862 s and 17.614 s) follow these power switches [SQL].
   Likely the main source of the visible "jump" and part of the "flash" [INFERRED].

2. **Full-resolution GPU readback on the shared RenderThread (app, fixable).**
   `RenderProxy#copyHWBitmapInto readback` on `pool-26-thread-1` took 114.7 ms at t=18.497 s (and 21 ms
   at t=5.708 s) [SQL]. It runs as `copyImageInto` on the process' single RenderThread, which includes a
   97 ms `vkAllocateMemory` of 25 MB [SQL]. The main thread's `Choreographer#doFrame` blocked in
   `postAndWait` for 109 ms, the next frame took 84 ms [SQL]. Code doing `HARDWARE -> ARGB_8888`
   copies during a fold: `HomeFrames.incoming` (`hardware.copy(...)`, the 2448x1848 Home capture),
   and also `GlassCapture`, `MovingSceneCapture`, `WorkspaceFrames`, `HomeNativeCapture` [SQL for the
   slice; which caller ran on pool-26 is INFERRED: logcat showed `HomeFrames.incoming` JIT-compiled at
   the first Duo fold].

3. **Other long app frames:** `DrawFrames` 62.5 ms (t=10.709 s), 45.3 ms (t=18.252 s), 54.7 ms
   (t=24.397 s) [SQL]. Cause not yet identified (likely first-use texture uploads of the captured
   frames) [GAP].

4. **10 Hz layer:** in each Duo session one of the two `DuoB8MovingAppPixels` layers is composited
   exactly every 100 ms (e.g. #157665 5.49–8.91 s) [SQL]. It is probably the panel on the display that is
   being switched off / in low-power refresh, so it may not be visible [INFERRED, GAP: not verified].

5. **Flash:** `B8BufferLayer.draw` clears every frame to black before painting. If a frame is painted
   before its content is ready, a black frame could appear [INFERRED, GAP: no frame captures in trace].

## Fix applied (same day)
- New `HardwareReadback.scaled()`: the GPU draws the capture scaled to the composed size (max 1440 px)
  into a small HARDWARE bitmap, and only that is read back. Used by `HomeFrames.incoming` and
  `WorkspaceFrames.incoming` (the two readbacks that run in the app process; GlassCapture /
  MovingSceneCapture run in the helper process and have their own RenderThread).
- `prepareToDraw()` on the composed image, mip levels and Home layer before delivery.

## Before / after (same procedure: 3 folds + 3 unfolds, 25 s trace) [SQL]
| | before | after |
|---|---|---|
| worst `copyHWBitmapInto readback` | 114.7 ms | 10.5 ms |
| app frames > 16 ms (`doFrame`/`DrawFrames`) | 24 (7 screen switches) | 13 (5 screen switches) |
| app frames > 40 ms | 10 | 4 |
| worst app frame | 109.2 ms | 73.2 ms |
| `setPowerMode` (screen switch) | 133–171 ms | 134–181 ms (unchanged, system) |

User feedback after the fix: "meglio" (smoother).

## Evening update: submit pacing + Duo vs Live comparison
- B8 pipeline was latch-paced (next frame only after SurfaceFlinger latched the previous one): ~55 FPS.
  Now submit-paced (B8FramePipeline.submitted) + B8BufferLayer.canDraw() (wait a vsync when all buffers
  are held, no BUFFER_STARVED logging). App counters: inner 102-114 FPS, cover 55-70 (60 Hz during the
  fold), 0 buffer misses.
- Same 3 folds + 3 unfolds, Duo Mode vs Live Screen Mode traces [SQL]:
  - Duo: SurfaceFlinger composites the DuoB8MovingAppPixels layers at 113-120/s, only 2 gaps
    (33 ms, 67 ms). App frames > 16 ms: 10, worst 42 ms.
  - Live: "Duo live cover preview" layer frames with gaps up to 105 ms; app frames > 16 ms: ~90,
    several 100-184 ms (DrawFrames during setPowerMode).
  - User: slow folds look the same in both modes; Duo hiccups only on FAST folds.
- Cause for fast folds [SQL from app timeline]: Duo's first frame arrives 146-215 ms after the session
  starts (PREWARM -> DIRECT_FIRST_PRESENT). Breakdown: Home capture preflight guard 20-30 ms (up to 100),
  screenshot 5-8 ms, build 64-92 ms (software composition at 1440 px + 7 CPU mip levels), renderer
  preparation 20-50 ms, first present 25-45 ms. Live mode shows live content and has no capture step.

## Still open
- First frames of each session: `vkAllocateMemory` of 18–25 MB (B8 buffer slots 2448x1848 and
  textures) costs 15–28 ms each on this driver; `Bitmap#prepareToDraw 1440x1087` itself took 29 ms
  (allocation) [SQL]. Worst remaining app frame 73 ms at session start.
- Throughput: the app's own counters report ~55–57 submitted FPS on both panels during the fold
  (inner raster 2448x1848 at 100% effect resolution), not 120. Lowering "Glass / effect resolution"
  to 75% should raise it; not measured yet.
- Screen switch stall (finding 1) is system-side.

## Queries
See `%TEMP%\dfl-perfetto\q3.sql`, `q4.sql` and `q5.sql` (recorded in this session). Key ones:
- frame gaps: `LAG(ts) OVER (PARTITION BY name ORDER BY ts)` on `slice` where
  `name GLOB 'DrawLayer: DuoB8MovingAppPixels*'`, keep gaps > 17 ms.
- power switches: `slice` where `name GLOB 'setPowerMode*'`.
- app long frames: `slices.with_context` `thread_slice` where `process_name='org.duofold.live.test'`,
  `depth=0`, `dur > 16e6`.
