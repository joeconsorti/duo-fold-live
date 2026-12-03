# 3.7.0 — Smoother Duo Mode, Glass Lab, launcher cooperation (community release)

Based on the official 3.6.0 reconstructed source; includes the 3.6.1 community fixes. Tested on one SM-F971B / Android 17. Details and measurements: README "What's new in 3.7.0" and `docs/perfetto-duo-mode-jank-2026-12-02.md`.

- Duo Mode frame pipeline is submit-paced (max 2 frames in flight, release-fence buffer reuse); a panel with no free buffer waits a vsync instead of drawing a dropped frame. Inner screen 102–114 submitted FPS (was ~55).
- Home/workspace capture is scaled on the GPU before readback (`HardwareReadback`, max 1440 px) and the wallpaper crop is cached per panel size (`WallpaperScaleCache`). Worst readback 114.7 → 10.5 ms; capture build 64–92 → 27–32 ms.
- Glass shader: removed per-pixel work disabled since v6; rim reflection sampled only inside the rim band. Corners blend the two bevels smoothly (no diagonal crease).
- Glass Lab in Make it yours with Apply to app: Liquid Glass width, Intensity (strength), Corner radius (glass and moving window). Liquid Glass on the main screen is an on/off switch.
- Home task of launchers with several activities (e.g. Folio) is accepted; Home is observed, never moved.
- New read-only `DuoStateProvider` (`content://<package>.state/state`: enabled, api) so launchers can pause their own fold effect and stay-awake helper while the animation is on (Folio PR #726).
- 3.6.1: Duo Mode no longer stops on the launcher after lock/unlock (transparent overlay / stale faded window rule, `HomeStaleFadeTest`); sharp remembered Home image instead of the blurred placeholder (`B8SharpPolicyTest`).
- Known limits: very fast folds still start 150–210 ms late (both panels must be powered); occasional unlock wallpaper flashing remains.

# 3.5.4 — Cover-close continuity and motion presets

- Promote the user-tested alpha.7 normal-mode closure behavior: let Android release the cover request at full closure, with the same 1000 ms fallback and cancellation safeguards. User testing on SM-F971U reported that the full-close blackout disappeared. The separate mid-fold display-switch blackout remains.
- Add Smooth (120 ms) and Fast (30 ms) beneath Motion smoothness, using the Animation Behavior selection style. Each preset immediately sets the slider. Manual slider values remain available; Reset smoothness selects Smooth.
- Smooth is the new default, applied once on install/upgrade. Later preset and manual choices persist.
- Remove the obsolete closing cover power-pulse experiment, its toggle, and its saved setting.
- Include the user-confirmed landscape preview fix: clean and reflected cover previews follow the physical hinge and fit their display orientation.
- Retain bounded fold-only wake recovery and closure diagnostics. No change to the tested closure timeout or rendering geometry during stable promotion.
- Known limits: tested on SM-F971U / Android 17. Screenshot mode remains experimental; custom-wallpaper unlock flashing and the mid-fold display switch remain separate issues.

## 1.6.0 — Tested performance release

Promotes 1.6.0-alpha.4 behavior unchanged. Only stable version metadata and release documentation differ.

- 1 ms minimum wait between completed interactive angle polls, without overlapping requests.
- Direct vsync glass rendering, half-resolution by default, optional full resolution.
- Motion smoothness slider: 12–120 ms, default 12 ms.
- Existing handoff angles, screenshot mode, wallpapers, and settings preserved.
- User testing on SM-F971U reported smooth behavior and last-active samples of 55.7 cover / 108.1 inner submitted FPS. These are not guaranteed panel FPS or controlled benchmarks; angle age is not end-to-end latency.
- Screenshot removal and unlock wallpaper flash remain separate future work.

## 1.5.4 — Regional Fold 8 setup

- Enable the SM-F971 regional family on Android 17, including unlocked U1 and Canadian W, in wallpaper setup and both display controllers.
- Keep Samsung component/API checks, named concurrent-display-state discovery, and wallpaper configuration readback. Regional firmware compatibility remains experimental.
- Report model/OS eligibility separately from Shizuku authorization and verified wallpaper configuration.
- Refresh helper process versions after upgrade. No animation, capture, timing, or settings migration changes.
- SM-F966 / Fold 7 on Android 16 remains outside this wallpaper profile.

# Changelog

## v1.5.1 — privacy-clean public release (versionCode 24)

- Neutral application ID, code namespaces, component authorities, diagnostics, and signing certificate.
- Duo Fold Live branding throughout app interfaces and internal app identifiers.
- Installs separately from older private builds; old app data is not overwritten or migrated.
- Retains guided first-install setup, both animations, custom photo wallpaper, and mandatory Samsung hinge wallpaper configuration.
- Upstream license and attribution notices remain intact.

The rendering/handoff pipeline is unchanged. The custom-wallpaper unlock flash remains unresolved. Setup and the renamed helper components require handset verification.
