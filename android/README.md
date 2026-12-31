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


## Module pack manager and runtime (initial implementation)

Open **Manage module packs** from the Island home screen to import ZIP packs,
inspect installed modules, enable/disable individual modules, remove packs,
grant Android notification-listener access, and inspect recent module logs.

The runtime currently detects:
- `notification.posted` and `notification.removed` through Android's
  user-granted Notification Listener access.
- `battery.changed` while the Island overlay foreground service is running.

A trigger uses an `event` string, optional equality-based `filter` object,
and optional `action` ID. When it matches, the named action runs.

Actions use the agreed sequential format:

```json
{
  "actions": {
    "open_music": {
      "operations": [
        { "type": "application.open", "package": "com.spotify.music" },
        { "type": "url.open", "url": "https://open.spotify.com" }
      ]
    }
  }
}
```

Implemented safe operation types in this first runtime:
- `application.open`: opens an installed app by package name.
- `url.open`: opens HTTP(S) links only.

Execution stops at the first failure and logs the module, action, operation
number, and failure reason. Unsupported operation types fail closed.

This is an initial working runtime, not the complete final schema. Custom
display rendering, the full trigger/event catalogue, richer filter operators,
system/media/notification controls, and Google Clock integration still need
implementation and device testing. Notification access and overlay access
are separately granted by the user in Android Settings.


## Module runtime coverage

Trigger filters accept direct equality values or operator objects:
`eq`, `neq`, `gt`, `gte`, `lt`, `lte`, `contains`, `exists`, and `in`.
Triggers currently dispatched by the app include notification posted/removed,
battery charging started/stopped, battery low/okay/changed, screen on/off,
airplane mode, Wi-Fi state, Bluetooth radio state, network connectivity,
USB attach/detach, headset connection, ringer mode, package install/remove/
update, media notification changes, call notifications, and best-effort timer/
stopwatch notifications from clock apps.

Supported action operations currently include application.open, url.open,
settings.open, settings.wifi, settings.bluetooth, settings.notification_access,
notification.open, media.play/pause/next/previous/toggle, island.expand/
collapse/dismiss, and Island-owned timer and stopwatch start/pause/resume/
reset/stop. Operations execute in order and stop at the first failure.

Display handling currently renders a lightweight text pill for matching
modules. Built-in display types use title/message/subtitle component bindings;
`{{field}}` values are read from the event payload. The renderer supports a
compact pill and a larger expanded text state. This is a foundation, not yet
the complete visual component library: custom images, waveforms, progress
visualizations, button layouts, and state-specific custom component trees
remain to be implemented.
