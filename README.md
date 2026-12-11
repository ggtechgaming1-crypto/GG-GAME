# 🎮 Neon Dodge — GG Game

A fast, dependency-free **Android arcade dodger** written in **pure Java** (no Gradle,
no AndroidX, no Kotlin) and built **entirely on-device inside Termux** using `aapt2`,
`javac`, `d8` and `apksigner`.

Steer a neon ship with your finger, dodge spinning meteors, and survive the giant
**comedy boss monsters** that chase you and *laugh at you* when they win.

---

## ✨ Features

| Feature | Description |
|---|---|
| 🚀 **60 FPS neon visuals** | `SurfaceView` + dedicated render thread, glow/gradient canvas painting |
| 👾 **5 comedy bosses** | MOTU NAHID, GULAB GUNDA, DILSHAD DON & friends — each with its own name tag |
| 😂 **Boss laugh audio** | Procedurally synthesized "HAHAHA" (falling pitch) played when a boss kills you |
| 🎵 **Procedural chiptune music** | All sound is generated at runtime in Java — **zero audio asset files** |
| 📈 **Endless difficulty ramp** | Spawn rate and speed scale with survival time |
| 🏆 **Best score persistence** | Saved with `SharedPreferences` |
| 📳 **Screen shake + haptics** | Impact feedback on crashes and boss entry |
| 🔇 **Mute toggle** | One-tap audio on/off from the HUD |
| 📱 **No permissions** | `AndroidManifest.xml` requests **zero** permissions |

---

## 📂 Project Structure

```
.
├── app/
│   ├── AndroidManifest.xml              # package, uses-sdk, exported launcher
│   ├── res/
│   │   ├── drawable/                    # adaptive launcher icon layers
│   │   ├── mipmap-anydpi-v26/           # ic_launcher.xml
│   │   └── values/                      # colors.xml, strings.xml
│   └── src/com/gg/neondodge/
│       ├── MainActivity.java            # lifecycle, fullscreen + immersive flags
│       ├── GameView.java                # SurfaceView + render/sim loop, input, prefs
│       ├── GameEngine.java              # pure logic: entities, spawn, collision, score
│       ├── NeonRenderer.java            # all Canvas drawing (ship, meteors, bosses, HUD)
│       ├── Music.java                   # procedural synth + SFX (roar, crash, laugh)
│       └── EngineSelfTest.java          # headless logic self-test
├── deps/                                # (gitignored) debug keystore created on first build
├── tools/
│   ├── zipalign_py.py                   # pure-python 4-byte zipalign fallback
│   └── check_apk.py                     # APK sanity / alignment validator
├── .github/workflows/build.yml          # CI: build + verify APK on every push
├── build.sh                             # one-shot build pipeline
├── CONTRIBUTING.md
├── LICENSE
└── README.md
```

---

## 🔨 Build (on-device, Termux)

### Requirements

```bash
pkg install aapt2 openjdk-17 python3 zip apksigner
```

You also need an `android.jar` (API 33) available to the build. The script looks for
it in `libs/android.jar`, `deps/android.jar` or the toolkit path.

### Run

```bash
bash build.sh
```

The pipeline runs in this exact order:

1. `aapt2 compile` — compiles `app/res`
2. `aapt2 link` — generates `R.java` + base APK shell
3. `javac -source 8 -target 8 -classpath android.jar` — compiles Java
4. `d8 --min-api 21 --lib android.jar` — dexes to `classes.dex`
5. repack `classes.dex` at APK root
6. 4-byte `zipalign`
7. `apksigner sign` (v1 + v2)

Output: **`Neon-Dodge.apk`** in the repo root (gitignored — build artifacts are
never committed, so the repo stays source-only).

### Verify the artifact

```bash
apksigner verify --verbose Neon-Dodge.apk
```

Expected:

```
Verifies
Verified using v1 scheme (JAR signing): true
Verified using v2 scheme (APK Signature Scheme v2): true
```

---

## 🕹️ How to Play

- **Drag anywhere** on the screen to move the ship horizontally.
- Meteors fall faster and spawn quicker the longer you survive.
- Big green monsters cruise sideways — **do not touch them**.
- If a **boss** kills you, it plays a laugh and the screen shows `HAHAHA!!`.
- **Tap RESTART** (or the button on the game-over overlay) to retry.
- **Tap the speaker icon** in the HUD to mute/unmute.

---

## 🧠 Architecture Notes

The code deliberately separates **logic from presentation**:

- `GameEngine` has **no Android UI dependencies** — it owns the virtual arena
  (`1000 × 1600`), entity arrays, spawn timers, difficulty curve and collision math.
- `GameView` owns the thread, timing (`dt` in seconds), input mapping and persistence.
- `NeonRenderer` receives `scale / offX / offY` and only paints — it never measures views.
- `Music` synthesizes PCM into `short[]` buffers once, then reuses them via `AudioTrack`.

This makes the game testable headlessly (`EngineSelfTest`) and easy to port.

---

## 📜 License

MIT — see [LICENSE](LICENSE).
