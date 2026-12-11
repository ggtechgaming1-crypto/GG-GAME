# Contributing to Neon Dodge

Thanks for wanting to help! This is a deliberately tiny, dependency-free Android
game, so please keep contributions in that spirit.

## Ground rules

- **Pure Java only** — no Kotlin, no Gradle, no AndroidX, no Compose.
- **No external dependencies** — the whole game must keep building with just
  `aapt2`, `javac`, `d8` and `apksigner`.
- Keep the code readable: small methods, clear names, no magic numbers without a
  named constant.
- Never commit build output (`*.apk`, `build/`) or keystores (`*.keystore`).

## Project layout

| Path | Purpose |
|---|---|
| `app/AndroidManifest.xml` | Manifest (`minSdk 21`, `targetSdk 33`) |
| `app/res/` | Resources: colors, strings, launcher icon |
| `app/src/com/gg/neondodge/GameEngine.java` | Headless game logic (no Android imports) |
| `app/src/com/gg/neondodge/NeonRenderer.java` | All `Canvas` drawing |
| `app/src/com/gg/neondodge/Music.java` | Procedural PCM synth (music + SFX) |
| `app/src/com/gg/neondodge/GameView.java` | `SurfaceView` + game loop + input |
| `app/src/com/gg/neondodge/MainActivity.java` | Entry point, lifecycle |
| `app/src/com/gg/neondodge/EngineSelfTest.java` | Headless assertions (no Android needed) |

## Dev workflow

```bash
# 1. Run the headless logic tests (fast, no Android runtime needed)
javac -source 8 -target 8 -d "$PREFIX/tmp/ggselftest" \
  -classpath /path/to/android.jar \
  app/src/com/gg/neondodge/GameEngine.java \
  app/src/com/gg/neondodge/EngineSelfTest.java
java -classpath "$PREFIX/tmp/ggselftest" com.gg.neondodge.EngineSelfTest
# -> RESULT: PASS

# 2. Build the APK
bash build.sh

# 3. Verify the signature
apksigner verify --verbose Neon-Dodge.apk
```

## Pull request checklist

- [ ] `EngineSelfTest` prints `RESULT: PASS`
- [ ] `bash build.sh` finishes with `BUILD OK`
- [ ] `apksigner verify` reports v1 and v2 as `true`
- [ ] No new files in `build/` or new `*.keystore` committed
- [ ] README updated if you changed behaviour or the build

## Adding a new boss name

Boss names live in `GameEngine.MONSTER_NAMES`. Add a short, funny, friendly name
for a monster that "laughs" when it wins. Keep it ASCII and under ~14 characters
so it fits on screen.

## Reporting bugs

Please include your Android version, device model, and whether sound was muted.
