# Panama Native Bridge

This note describes how the `panama` branch wires Robocode's Java UI to the
native `rcvulkand` renderer.

## Scope

- `BattleView` keeps the normal Java2D renderer, but can optionally replace the
  battlefield image with a frame produced by `rcvulkand`.
- `RenderFrameBuilder` remains the shared snapshot format producer. The same
  protobuf frame can still be sent to the external gRPC pipeline, while the
  Panama path consumes it in-process.
- `PanamaVulkanBattleRenderer` owns the optional render path and falls back to
  Java2D when native rendering is unavailable.
- `PanamaVulkanBridge` is the actual Project Panama / Foreign Function and
  Memory bridge. It is written reflectively so the project can still compile
  with Robocode's Java 8 target.
- `robocode.content` copies the `rcvulkand` DLL, shaders, models, and fallback
  ground texture into `.sandbox/rcvulkand`.
- `robocode-panama-vulkan.bat` starts Robocode with JDK 21+ native access
  enabled and sets the library / asset-root system properties.

## Runtime Flow

1. At battle start, `BattleView` records the `BattleRules` and enables the
   existing render-frame export lifecycle.
2. On each turn, `BattleView` builds a `RenderFrame` from the Robocode
   `ITurnSnapshot`.
3. If `render.pipeline.panama.vulkan.enabled=true`,
   `PanamaVulkanBattleRenderer` sends that frame to `PanamaVulkanBridge`.
4. The bridge opens `rcvulkand.dll`, verifies ABI version and struct sizes, then
   creates one native renderer and one native scene.
5. Each Java `RenderFrame` is translated into native scene commands:

| Java data | Native command |
| --- | --- |
| round, turn, battlefield size, view size | `RCVULKAND_SCENE_CMD_BEGIN_FRAME` |
| alive robot position, body/gun/radar heading, body color | `RCVULKAND_SCENE_CMD_ADD_ROBOT` |
| fired/moving bullet paint position, power, color | `RCVULKAND_SCENE_CMD_ADD_BULLET` |
| new turn reset | `RCVULKAND_SCENE_CMD_CLEAR` |

6. Native `getFrame(scene, renderer)` draws the scene and returns an
   `rcvulkandFrame` containing BGRA8 pixels.
7. Java copies those pixels into a `BufferedImage.TYPE_INT_ARGB` image and draws
   it inside the existing `BattleView` canvas. Robot names and energy text are
   still drawn by Java2D on top of the native frame.

## ABI Contract

The Java side mirrors the C ABI in `rcvulkand/include/panama_api.h`.

- ABI version: `4`
- `rcvulkandSceneCommand` size expected by Java: `144` bytes
- `rcvulkandFrame` size expected by Java: `32` bytes
- Main symbols used by Java:
  - `rcvulkand_abi_version`
  - `rcvulkand_sizeof_scene_command`
  - `rcvulkand_sizeof_frame`
  - `sceneCreate`, `sceneApply`, `sceneDestroy`
  - `rendererSetAssetRoot`, `rendererInstance`, `getFrame`, `rendererDestroy`

The bridge fails closed: if the JDK has no `java.lang.foreign`, the DLL cannot
be found, the ABI does not match, or the returned frame is invalid, Robocode logs
one message and continues with the Java2D renderer.

## Launching

The Panama path is easiest to start from Robocode's assembled sandbox. The key
requirement is that the native DLL is visible from the sandbox, normally as:

```text
Final/robocode/.sandbox/rcvulkand/librcvulkand.dll
```

`rcvulkand.dll` is also accepted. The launcher checks both names.

### Build And Copy

1. Build the native shared library from `Final/rcvulkand`:

```powershell
cd Final\rcvulkand
cmake --build build-mingw --target rcvulkand
```

If `build-mingw` has not been configured yet, configure it with the generator /
toolchain you normally use for this project first.

2. Assemble the Robocode sandbox:

```powershell
cd Final\robocode
.\gradlew.bat :robocode.content:assemble
```

This runs the `copyRcvulkandRuntime` task, which searches common native build
directories such as `../rcvulkand/build-mingw` and copies these into
`.sandbox/rcvulkand`:

- `librcvulkand.dll` or `rcvulkand.dll`
- `armpincer/**`
- `shaders/**`
- fallback `ground/blue_metal/**` textures

It also copies shader files into `.sandbox/shaders`, because the native renderer
still loads some shader paths relative to the process working directory.

If you only want to patch the sandbox manually, copy at least:

```powershell
mkdir .sandbox\rcvulkand
copy ..\rcvulkand\build-mingw\librcvulkand.dll .sandbox\rcvulkand\
xcopy ..\rcvulkand\armpincer .sandbox\rcvulkand\armpincer\ /E /I /Y
xcopy ..\rcvulkand\shaders .sandbox\rcvulkand\shaders\ /E /I /Y
xcopy ..\rcvulkand\shaders .sandbox\shaders\ /E /I /Y
```

### Run

Start from the sandbox directory:

```powershell
cd Final\robocode\.sandbox
.\robocode-panama-vulkan.bat
```

The launcher sets:

- `-Drender.pipeline.enabled=false`
- `-Drender.pipeline.panama.vulkan.enabled=true`
- `-Drender.pipeline.panama.vulkan.library=<rcvulkand dll>`
- `-Drender.pipeline.panama.vulkan.assetRoot=<rcvulkand armpincer asset dir>`
- `--enable-native-access=ALL-UNNAMED`

The script also adds the copied `rcvulkand` runtime directory and common MSYS2
runtime paths to `PATH`, so dependent DLLs can be resolved.

## Current Limits

- Native rendering currently covers the arena background, robots, and active
  bullets.
- Scan arcs, explosions, explosion debris, sentry border visuals, and robot text
  overlays are not fully native yet.
- The gRPC export path remains available independently; this branch only adds
  the in-process Panama path.
