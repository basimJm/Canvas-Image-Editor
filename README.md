# CanvasImage

Kotlin Multiplatform / Compose Multiplatform image editor SDK for Android and iOS: pick from gallery or camera,
then crop (with shape masks), rotate, flip, resize, adjust, filter, draw and add text, with undo/redo and export.

- Coordinates: `com.gitkmp.canvasimage:canvas-image:<version>`
- Targets: Android (minSdk 26), iOS (arm64, x64 simulator, arm64 simulator)
- Kotlin 2.2.0, Compose Multiplatform 1.8.2

## Screenshots

| Source picker | Editor | Light theme |
|---|---|---|
| <img src="docs/screenshots/acquisition.png" width="220"/> | <img src="docs/screenshots/editor-home.png" width="220"/> | <img src="docs/screenshots/editor-light.png" width="220"/> |

| Crop ratios | Crop shapes | Rotate / Flip / Resize |
|---|---|---|
| <img src="docs/screenshots/crop-ratios.png" width="220"/> | <img src="docs/screenshots/crop-shape-star.png" width="220"/> | <img src="docs/screenshots/rotate.png" width="220"/> |

| Adjust | Filters | Draw |
|---|---|---|
| <img src="docs/screenshots/adjust.png" width="220"/> | <img src="docs/screenshots/filters.png" width="220"/> | <img src="docs/screenshots/draw.png" width="220"/> |

| Text | Marks & layers | Result |
|---|---|---|
| <img src="docs/screenshots/text.png" width="220"/> | <img src="docs/screenshots/marks-layers.png" width="220"/> | <img src="docs/screenshots/result.png" width="220"/> |

| Sample app | Theme playground |
|---|---|
| <img src="docs/screenshots/sample-home.png" width="220"/> | <img src="docs/screenshots/sample-theme.png" width="220"/> |

## AI agent prompt

A copy-paste prompt for integrating CanvasImage with an AI coding agent: [docs/AI_AGENT_PROMPT.md](docs/AI_AGENT_PROMPT.md).

## Usage

```kotlin
CanvasImageEditor(
    config = CanvasImageConfig {
        features = setOf(EditorFeature.Crop, EditorFeature.Shapes, EditorFeature.Filters)
        theme = CanvasImageTheme.Dark
    },
    onResult = { result ->
        when (result) {
            is CanvasImageResult.Success -> result.images // encoded bytes + size + format
            is CanvasImageResult.Failure -> result.error
            CanvasImageResult.Cancelled -> Unit
        }
    },
    onDismiss = { /* user cancelled */ },
)
```

See `sample-compose` for a full example, including theme and feature configuration.

## Installing

### Android and Kotlin Multiplatform (Gradle, GitHub Packages)

GitHub Packages requires authentication even for public packages. Use a personal access token with `read:packages`.
Keep it in `~/.gradle/gradle.properties` (`gpr.user`, `gpr.key`) or in environment variables, never in source control.

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories {
        maven {
            url = uri("https://maven.pkg.github.com/basimjm/Canvas-Image-Editor")
            credentials {
                username = providers.gradleProperty("gpr.user").orElse(providers.environmentVariable("GITHUB_ACTOR")).orNull
                password = providers.gradleProperty("gpr.key").orElse(providers.environmentVariable("GITHUB_TOKEN")).orNull
            }
        }
    }
}

// commonMain of a KMP module (Gradle metadata resolves the Android and iOS variants)
implementation("com.gitkmp.canvasimage:canvas-image:<version>")
```

### Native iOS app (Swift Package Manager)

GitHub Packages does not host Swift packages, so the XCFramework is distributed as a GitHub Release asset.
In Xcode choose *File > Add Package Dependencies* and enter `https://github.com/basimjm/Canvas-Image-Editor`,
or add it to `Package.swift`:

```swift
.package(url: "https://github.com/basimjm/Canvas-Image-Editor", from: "<version>")
```

The framework is static and exposes `CanvasImage`. Host the editor from Compose by embedding a `ComposeUIViewController`
(see `sample-compose/iosApp`, if present, for the wrapper).

## Platform requirements

| | Android | iOS |
|---|---|---|
| Gallery | Android Photo Picker, no storage permission | `PHPickerViewController`, no permission prompt |
| Camera | Host app must declare `android.permission.CAMERA` to enable it | Host app must add `NSCameraUsageDescription` to Info.plist |
| Export formats | JPEG, PNG | JPEG, PNG |

Non-rectangular crop shapes always export as PNG so transparency is kept.

## Releasing (maintainers)

Nothing is published automatically.

1. Set the version: `-PVERSION_NAME=x.y.z` (default in `gradle.properties` is a `-SNAPSHOT`).
2. Maven artifacts (Android, KMP, iOS klibs):
   `./gradlew :canvas-image:publishAllPublicationsToGitHubPackagesRepository -PVERSION_NAME=x.y.z`
   with `gpr.user`/`gpr.key` (needs `write:packages`) supplied through Gradle properties or `GITHUB_ACTOR`/`GITHUB_TOKEN`.
   Use `publishToMavenLocal` to inspect artifacts first.
3. Swift Package: `scripts/package-xcframework.sh x.y.z` builds the XCFramework, zips it and generates `Package.swift`.
   Attach the zip to the GitHub Release `x.y.z`, then commit `Package.swift` and tag `x.y.z`.

## Known limitations

- iOS has not been verified on a physical device, and the camera flow is untested on both platforms end to end.
- The editor UI is English only and has no image-overlay UI yet.
- The public API is `0.x` and may change before 1.0.

## License

Apache License 2.0. See [LICENSE](LICENSE).
