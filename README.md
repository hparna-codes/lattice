# LATTICE

**Spatial Intelligence & Investigation Platform** for PICO OS 6 (native Kotlin, PICO Spatial SDK).
Turn information into evidence. Turn evidence into understanding.

Every investigation becomes a 3D evidence universe: claims extracted from sources (each with a
verbatim quote), green links where evidence agrees, red links where it conflicts, and an AI agent
that explains *why* sources disagree, weighs competing hypotheses and names the evidence still missing.

## Build

Requirements: JDK 17+ (the PICO CLI's JDK 21 works), Android SDK with platform 35, PICO CLI setup.

```powershell
.\gradlew.bat assembleDebug        # APK: app\build\outputs\apk\debug\app-debug.apk
.\gradlew.bat testDebugUnitTest    # unit tests
```

## Enable the AI agent (optional)

Add a Claude API key to `local.properties` (never committed):

```
anthropic.api.key=YOUR_KEY
```

Without a key the app runs the built-in offline demo investigation (a fictional town).

## Run

Install on the PICO emulator or a PICO headset: `pico-cli app install app\build\outputs\apk\debug\app-debug.apk`,
then launch **Lattice**. Tap a node to inspect it; use **Run agent** / **Find gaps** on the left panel.

## AI tools used

Built with Claude Code and the PICO CLI. In-app reasoning uses Claude (`claude-opus-5-5`) with structured outputs.

## License

MIT, see [LICENSE](LICENSE).
