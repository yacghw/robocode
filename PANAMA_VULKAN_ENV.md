# Panama Vulkan Build Requirements

## Build Entry Point

Release build:

```powershell
.\build-panama-vulkan.bat
```

## Host Requirements

- Windows x64
- JDK 21 or newer
- CMake 4.1 or newer
- MSYS2 UCRT64 C/C++ toolchain
- MinGW Makefiles generator support
- Vulkan-capable GPU driver

## Native Build Requirements

- Vulkan headers
- Vulkan loader library
- GLFW
- GLM
- spdlog
- Slang compiler, `slangc.exe`
- TinyGLTF source tree
- MinGW/UCRT C++ compiler

## Repository Requirements

- `rcvulkand` submodule present at `rcvulkand`
- `rcvulkand` branch: `panama-native`
- `rcvulkand` remote: `https://github.com/yacghw/rcvulkand.git`
- TinyGLTF source available to the build script

## Build Products

- `rcvulkand\build-mingw\librcvulkand.dll`
- `.sandbox\rcvulkand\librcvulkand.dll`
- `.sandbox\robocode-panama-vulkan.bat`

## Runtime Requirements

- JDK 21 or newer
- Vulkan runtime
- `rcvulkand` runtime directory on DLL search path
- native access enabled for the Java process

## Runtime Properties

- `render.pipeline.enabled=false`
- `render.pipeline.panama.vulkan.enabled=true`
- `render.pipeline.panama.vulkan.library`
- `render.pipeline.panama.vulkan.assetRoot`
