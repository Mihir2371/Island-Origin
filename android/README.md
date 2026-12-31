# BareIsland

A tiny Kotlin Android overlay facade. It draws only what your `Island.draw {}` callback asks it to draw.

## Build

Open the `android/` folder in Android Studio, or run `./gradlew assembleDebug` from this directory. The GitHub Actions workflow builds the debug APK automatically on pushes to `main`, pull requests, or manual dispatch.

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
```
