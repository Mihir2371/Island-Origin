# BareIsland

A tiny Kotlin Android overlay facade. It draws only what your `Island.draw {}` callback asks it to draw.

## Build

Open the `android/` folder in Android Studio, or run `./gradlew assembleDebug` from this directory. GitHub Actions builds the debug APK automatically on pushes to `main`, pull requests, or manual dispatch.

The included `gradlew` bootstraps Gradle 8.13 if Gradle is not already installed. The project uses Android Gradle Plugin 8.13.2, Kotlin 2.2.20, Java 17, compile/target SDK 36, and min SDK 26. No runtime libraries are required.

APK output: `app/build/outputs/apk/debug/app-debug.apk`.

## Overlay permission

Launch the app and grant Android's **Display over other apps** permission when prompted. The foreground service keeps the overlay alive while the process is backgrounded. Android and OEM policy may restrict overlays or foreground services.

## Drawing API

```kotlin
Island.start(context)
Island.size(widthPx = 260, heightPx = 42)
Island.position(yPx = 8)

Island.draw { canvas ->
    // Draw directly with android.graphics.Canvas.
}

Island.drawPill(260, 42, 24f, android.graphics.Color.BLACK)

Island.drawWaterdropNotch(
    widthPx = 220,
    heightPx = 48,
    radiusPx = 22f,
    tailWidthPx = 24f,
    tailHeightPx = 12f,
    color = android.graphics.Color.BLACK
)

Island.stop(context)
```

The drawing callback runs on the main/UI thread. Keep it fast and avoid blocking work. Dimensions are physical pixels, not dp.

This is a drawing foundation with a standard pill and optional iPhone-13-inspired waterdrop silhouette, not a complete animated Dynamic Island UI.


## Module pack parser (stage one)

The app includes `PackParser`, a lightweight ZIP/JSON reader. It does not
execute module code or activate triggers/actions.

The parser accepts a ZIP containing a root `index.json`, module JSON files
under `modules/`, and optional shared files under `assets/`. It validates
the pack manifest, module metadata, module IDs, referenced module paths, and
the top-level `triggers`, `display`, and `actions` JSON types. The inner
schemas for those three sections are intentionally preserved for later stages.

Example call after receiving a ZIP document URI from the Android file picker:

```kotlin
when (val result = PackParser.parse(context, zipUri)) {
    is PackParseResult.Success -> {
        val pack = result.pack
        // Show pack details and warnings before a later import/activation step.
    }
    is PackParseResult.Failure -> {
        // Show result.reason and any per-module result.details.
    }
}
```

The parser enforces archive, entry-count, JSON-size, and unpacked-size limits;
rejects unsafe ZIP paths and duplicate entries; skips invalid individual
modules when other valid modules remain; and reports warnings. It reads assets
as paths only, rather than decoding or retaining image bytes in memory.
