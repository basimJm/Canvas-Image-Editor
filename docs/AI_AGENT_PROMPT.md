# AI agent prompt: integrate CanvasImage

Copy everything in the block below into your AI coding agent (Copilot, Claude, Cursor, ...) inside your own app repository.

````text
You are a senior Kotlin Multiplatform / Compose Multiplatform engineer.
Integrate the CanvasImage image editor SDK into this project.

Rules
- Make minimal, non-destructive changes. Inspect the existing Gradle files, versions and architecture first. Do not delete or rename anything.
- Do not commit, push or publish. Do not hardcode tokens.
- Use only the public API listed below; do not touch the SDK's `internal` packages.
- Verify with a real build (Android assemble, iOS framework link) and report what actually ran.

Library
- Coordinates: com.gitkmp.canvasimage:canvas-image:<VERSION> (latest release of https://github.com/basimJm/Canvas-Image-Editor)
- Repository: https://maven.pkg.github.com/basimJm/Canvas-Image-Editor (needs a GitHub PAT with read:packages; read it from Gradle property gpr.key / env GITHUB_TOKEN and gpr.user / GITHUB_ACTOR, never hardcode)
- Requirements: Kotlin 2.2+, Compose Multiplatform 1.8+, Android minSdk 26, iOS 15+.

Steps
1. Add the GitHub Packages Maven repository (credentials from properties/env) to settings.gradle.kts dependencyResolutionManagement.
2. Add `implementation("com.gitkmp.canvasimage:canvas-image:<VERSION>")` to commonMain of the shared Compose module.
3. iOS: the host app's Info.plist must contain NSCameraUsageDescription if the camera source is enabled. The gallery needs no permission. Android needs no permission for the gallery; if the camera is enabled the SDK handles the runtime CAMERA request, so declare <uses-permission android:name="android.permission.CAMERA"/> in the host manifest.
4. Show the editor from a screen:

   CanvasImageEditor(
       config = CanvasImageConfig {
           features = setOf(EditorFeature.Crop, EditorFeature.Shapes, EditorFeature.Filters /* ... EditorFeature.* */)
           theme = CanvasImageTheme.Dark            // or Light, or a custom CanvasImageTheme(colors, shapes, typography)
           // export = ExportConfig(...)            // format, quality, max size
           // sources = ImageSourceConfig(...)      // gallery/camera, maxSelection
           // crop = ...                            // default aspect ratio
       },
       onResult = { result ->
           when (result) {
               is CanvasImageResult.Success -> { /* result.images: encoded bytes, size, format */ }
               is CanvasImageResult.Failure -> { /* result.error */ }
               CanvasImageResult.Cancelled -> { /* user backed out */ }
           }
       },
       onDismiss = { /* hide the editor */ },
   )

5. Handle every result case; show the bitmap by decoding the returned bytes. Note that non-rectangular crop shapes (circle, heart, star...) are always exported as PNG to preserve transparency.
6. Run the Android build and the iOS framework link task and fix any errors by root cause.

Deliverable: a short report listing files changed, dependencies added, commands run and their real results, and remaining issues.
````

Check the exact configuration property names against the version you install (see README and the Dokka docs); the sample app in `sample-compose` is the reference integration.
