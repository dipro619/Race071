# Neon Rush 07

A 100% offline, portrait, 3D endless car racing game for Android.

- **Language / UI:** Kotlin, Jetpack Compose (HUD, menus, overlays)
- **Renderer:** [Filament](https://github.com/google/filament) 1.57.1 (`filament-android`, `gltfio-android`)
- **No** Three.js, Vite, Capacitor or WebView. **No** `INTERNET` permission.
- **Assets:** every texture, mesh, the environment light and all audio are generated in code at start-up.
  The only binary assets in the APK are eight precompiled Filament materials (`.filamat`).

You drive the yellow/black number 07 car down a wet four-lane city road at night, dodge
traffic, collect coins and burn nitro. Speed climbs to 220 km/h (nitro adds up to 45 km/h more).

---

## 1. Get an APK from GitHub (no local setup needed)

### 1.1 Push the repo

```bash
cd neon-rush-android
git init
git add .
git commit -m "Neon Rush 07"
git branch -M main
git remote add origin https://github.com/<you>/<repo>.git
git push -u origin main
```

`gradlew`, `gradle/wrapper/gradle-wrapper.jar` and the compiled materials are part of the
repository on purpose - commit them.

### 1.2 Watch the build and download the APK

1. Open the repository on GitHub and go to the **Actions** tab.
2. The **Build APK** workflow starts on every push to `main`/`master`
   (or run it by hand: *Build APK -> Run workflow*).
3. When the run turns green, open it and scroll to **Artifacts**.
4. Download **app-debug** (contains `app-debug.apk`). **app-release** is also produced;
   it is signed with the debug keystore so it installs directly, but it is not store-ready.

The workflow is `.github/workflows/build-apk.yml`: `actions/checkout` -> `actions/setup-java`
(Temurin 17) -> `gradle/actions/setup-gradle` -> `./gradlew testDebugUnitTest` -> `./gradlew assembleDebug assembleRelease`
-> `actions/upload-artifact`.

### 1.3 Install

With a cable (USB debugging enabled on the phone):

```bash
unzip app-debug.zip
adb install -r app-debug.apk
```

Or copy `app-debug.apk` to the phone (USB, Bluetooth, cloud drive), tap it in a file
manager and allow *Install unknown apps* for that file manager when asked.

Requirements: Android 7.0 (API 24) or newer with OpenGL ES 3.0.

### 1.4 Verify it is really offline

1. Enable **Airplane Mode** (and make sure Wi-Fi is off).
2. Launch **Neon Rush 07**. The menu appears over the live 3D scene after a short
   start-up while textures are generated.
3. Press **PLAY** and check: steering (hold left / right half of the screen), **BRAKE**,
   **NITRO** (flames, wider view, meter drains then refills), coins raise the counter,
   hitting traffic ends the run.
4. Note the score on the **WRECKED** screen, then go to **MAIN MENU**: **BEST** shows it.
5. Force-stop the app (or reboot the phone), still in Airplane Mode, and reopen it:
   **BEST**, the **Graphics Quality** choice and the **Sound** switch are all remembered.
6. Optional proof: `adb shell dumpsys package com.neonrush.racer | grep permission`
   lists no `android.permission.INTERNET`.

---

## 2. Build locally (optional)

```bash
./gradlew assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew installDebug           # build + install on a connected device
```

Needs JDK 17 and the Android SDK (platform 34, build-tools 34). Android Studio
(Koala or newer) opens the folder directly.

```bash
./gradlew testDebugUnitTest      # 12 JVM tests, no device needed
```

The tests cover the two things that can be checked without a GPU: mesh generation
(`MeshBuilderTest`: triangle winding faces outward, tangent-frame quaternions decode to
the surface normal, UV mapping) and the driving model (`RaceSessionTest`: cruise speed
tops out at 220 km/h, nitro drains / locks out / recharges, braking floor, steering
clamp and lane settling, scoring). CI runs them before building the APKs.

---

## 3. Controls

| Input | Action |
|---|---|
| Hold left half of the screen | Steer left (continuous across lanes) |
| Hold right half of the screen | Steer right |
| Release | Car settles into the nearest lane |
| **BRAKE** (bottom-left) | Brake down to 40 km/h, nose dips, brake lights flare |
| **NITRO** (bottom-right) | Boost while the meter lasts: flames, wider FOV, camera shake |
| Pause button / system Back | Pause overlay (Resume, Restart, Main Menu) |

Score = metres driven + 50 per coin. Best score, total coins, quality preset and the
sound switch are stored in `SharedPreferences`.

---

## 4. Project layout

```
app/src/main/java/com/neonrush/racer/
  MainActivity.kt            single activity, immersive portrait
  game/
    GameController.kt        frame callback: simulation -> world -> camera -> audio -> UI state
    RaceSession.kt           pure driving model (speed, nitro, lanes, score); no rendering code
  engine/
    RenderEngine.kt          Filament lifecycle, swap chain, render loop, post-processing per preset
    FrameClock.kt            delta clamping (50 ms) + fixed 1/120 s simulation steps
    QualityPreset.kt         LOW / MEDIUM / HIGH and the layer bits
    ReflectionPass.kt        mirrored camera -> half-resolution render target for the wet road
    ProceduralIbl.kt         night-sky cubemap + mips, SH irradiance, skybox
    ProceduralTextures.kt    asphalt, puddles, brick, rusty metal, carbon weave, droplets, windows, signs, livery, sprites
    MeshBuilder.kt           one vertex format for everything; quads, boxes, tapered segments, cylinders
    SceneKit.kt              material library + entity / transform / renderable helpers
  world/
    Track.kt                 lane maths and track constants
    CityChunkFactory.kt      batches a whole city block into four draw calls
    RoadSystem.kt            recycles 8 blocks forever, pooled street-lamp lights
    TrafficPool.kt           12 pooled cars, lane following, "never a full wall" rule, collision test
    CoinPool.kt              28 pooled coins laid in runs
    RainSystem.kt            static streak mesh scrolled and sheared by the transform only
  vehicle/
    PlayerCar.kt             car.glb loader (gltfio) with procedural fallback, all car animation and effects
    CarMeshFactory.kt        procedural player car, wheels, traffic bodies, effect meshes
  audio/AudioEngine.kt       AudioTrack synthesiser: engine, wind, rain, nitro, coin, crash
  storage/GameStorage.kt     SharedPreferences
  ui/                        Compose: GameScreen (HUD), Menus, Theme, GameUiState
app/src/test/java/com/neonrush/racer/
  MeshBuilderTest.kt, RaceSessionTest.kt   JVM unit tests
app/src/main/assets/
  materials/*.filamat        compiled from /materials/*.mat (committed)
  models/                    put car.glb here (optional, see section 6)
materials/*.mat              Filament material sources
tools/compile-materials.sh   rebuilds the .filamat files after editing a .mat
tools/make-car-glb.mjs       generates tools/sample-car/car.glb (sample model for the gltfio path)
```

### Frame budget measures

- Delta time clamped to 50 ms; the simulation always advances in fixed 1/120 s steps.
- Nothing is allocated while driving: 8 road blocks, 12 traffic cars, 28 coins and the
  lamp lights are created once and recycled.
- A city block (all buildings, lit windows, lamps, signs) is four draw calls; identical
  road and pavement geometry is shared by all blocks.
- Rain is one static vertex buffer; only two transforms change per frame.
- Dynamic resolution is always on, within the range of the selected preset.
- Textures: the largest is 1024 x 1024 (limit in the brief: 2048).

---

## 5. Graphics presets

| | LOW | MEDIUM | HIGH |
|---|---|---|---|
| Dynamic resolution range | 50-75 % | 60-100 % | 70-100 % |
| Anti-aliasing | none | FXAA | 4x MSAA + FXAA |
| Bloom | off | 4 levels | 6 levels |
| Wet-road reflections | IBL + roughness only | IBL + roughness only | planar pass at half resolution + IBL |
| Shadow maps | off | off | on |
| Street-lamp point lights | 2 | 4 | 6 |
| Headlight spot light | off (additive pool only) | on | on |
| Rain streaks | 160 | 450 | 900 |
| Vignette | off | on | on |
| Fog, ACES tone mapping, teal/orange grade | on | on | on |

Change the numbers in `engine/QualityPreset.kt`. To also enable the planar pass on
MEDIUM set `planarReflection = true, reflectionScale = 0.5f` (or lower) there.

---

## 6. Using your own `car.glb`

No model file ships with the project: the car you see is the procedural mesh from
`CarMeshFactory.player()` (the main menu footer says `PROCEDURAL CAR`).

To replace it, save a binary glTF as `app/src/main/assets/models/car.glb` and rebuild.
`PlayerCar` then loads it through gltfio and the footer changes to `CAR.GLB`.

A ready-made sample is included so you can try that path straight away:

```bash
cp tools/sample-car/car.glb app/src/main/assets/models/car.glb
```

`tools/sample-car/car.glb` (900 triangles, embedded 256 px livery, clear-coat extension,
named wheel nodes, a `taillight` material) is generated by `node tools/make-car-glb.mjs`
from the same dimensions as the procedural car, and passes the Khronos glTF validator
with 0 errors and 0 warnings. It is drawn by gltfio's standard material, so it has the
clear coat but not the raindrop detail of the procedural paint.

- Keep it under 100k triangles with textures of 2048 x 2048 or smaller, embedded in the `.glb`.
- Orientation: +Y up, nose toward +Z (the glTF convention). It is centred, placed on the
  ground and scaled to 4.4 m automatically.
- Optional node names `wheel_fl`, `wheel_fr`, `wheel_rl`, `wheel_rr` (all four needed):
  those nodes are spun and the front pair steered. Without them the procedural wheels are added.
- Optional: any material whose name contains `tail` or `brake` gets its emissive factor
  driven by the brake.
- glTF PBR extensions handled by Filament's ubershader (clear coat, emissive strength,
  transmission, ...) work as authored. The raindrop detail is part of the procedural
  paint material only.
- Flames, tyre spray, contact shadow, headlight pool and tail glow are procedural and
  are positioned for a 4.4 m car in both cases.

---

## 7. Editing materials

The `.filamat` files in `app/src/main/assets/materials/` are compiled from `materials/*.mat`
and committed, so neither CI nor a local Gradle build needs Filament's `matc`.

After changing a `.mat`:

```bash
./tools/compile-materials.sh     # downloads matc 1.57.1 for Linux/macOS on first run
```

`matc` must match the `filamentVersion` in `app/build.gradle.kts`; if you bump one,
bump the other and recompile, otherwise Filament refuses to load the materials.

---

## 8. Things worth knowing

- **Look tuning.** Light levels are authored against an exposure of 1.0, so an emissive
  value of 1.0 is display white before tone mapping. The main dials are the sun and lamp
  intensities (`RenderEngine`, `RoadSystem.LAMP_LUMENS`), `emissiveStrength` on the facade,
  the bloom block in `RenderEngine.applyQuality`, and the sky colours in `ProceduralIbl`.
- **"Instancing".** Filament 1.57.1's Java API has no per-instance transform buffer, so the
  city uses the other option the brief allows: batched draw calls plus shared geometry.
- **Reflections.** The planar pass draws buildings, signs, lamps and vehicles; rain,
  ground and additive glows are excluded through layer masks.
- **Driving model** numbers (acceleration, nitro drain, ramp time) are constants at the
  bottom of `game/RaceSession.kt`.
