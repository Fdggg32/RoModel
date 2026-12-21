# RoModel

**RoModel** (`com.logosforgestudios.romodel`) is a landscape-first Android 3D modeling, rigging, lighting, and Google Filament PBR studio built with Material You (Material 3) Jetpack Compose. Powered by a native C++17 NDK mesh engine, it brings real-time physically based rendering, skeletal animation, and multi-format export directly to Android devices.

- **Repository:** [https://github.com/GoyDevv/RoModel](https://github.com/GoyDevv/RoModel)
- **Package:** `com.logosforgestudios.romodel`
- **Orientation:** Landscape (`sensorLandscape`)

## Features

- **Google Filament Vulkan/GLES PBR + Studio IBL Reflections:** Real-time physically based shading with Vulkan and OpenGL ES backends and studio image-based lighting reflections.
- **Manageable Post-Processing:** Per-scene toggles and controls for Tone Mapping (ACES, AgX, Filmic, Linear), Bloom, SSAO, Vignette, Fog, and FXAA.
- **Recursive Hierarchy Explorer:** Nested scene tree with inline visibility checkboxes for organizing complex models, rigs, and lights.
- **Unified Collapsible Properties:** Streamlined inspector with collapsible sections and unlimited numeric transform inputs for position, rotation, and scale.
- **Custom Parts & Procedural Primitives:** Create and edit custom parts alongside procedural primitives, mesh operations, and sculpting tools.
- **All 5 Light Types:** Full scene lighting support for Directional, Sun, Point, Spot, and Focused Spot lights.
- **R6/R15 Skeletal Rigging & Keyframe Timeline:** Built-in R6 and R15 character rig templates, bone hierarchies, skinning, and a keyframe animation timeline.
- **Full-Screen Video/Memory Settings:** Dedicated full-screen configuration for rendering backend, quality scaling, and memory budgets.
- **Multi-Format Export:** Native `.romodel` project format plus `.obj`, `.stl`, `.glb`, `.rbxmx`, and offscreen PNG export.

## Screenshots

_Screenshots coming soon._

## Architecture

| Layer | Technology |
| :--- | :--- |
| **UI & App Framework** | Kotlin + Jetpack Compose (Material 3 / Material You) |
| **3D Renderer** | Google Filament `1.69.5` (Vulkan / OpenGL ES) |
| **Native Mesh Engine** | C++17 Android NDK (`libromodel_core.so`) |
| **Packaging** | Universal 32-bit + 64-bit APK (`armeabi-v7a`, `arm64-v8a`, `x86_64`) |

## Building from Source

### Prerequisites

- **JDK 17**
- **Android SDK 35** (`platforms;android-35`, `build-tools;35.0.0`)
- **Android NDK** (`26.3.11579264`) and **CMake** (`3.22.1`)

### Build Release APK

```bash
git clone https://github.com/GoyDevv/RoModel.git
cd RoModel
./gradlew assembleRelease
```

The universal release APK is output to `app/build/outputs/apk/release/`.
