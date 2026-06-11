param(
    [switch]$FreshConfigure,
    [switch]$FullBuild,
    [switch]$Run,
    [int]$Jobs = 4,
    [string]$MsysPrefix = "C:\msys64\ucrt64",
    [string]$BuildDir = "build-mingw",
    [string]$BuildType = "Release",
    [string]$Slangc = "",
    [string]$TinyGltfSource = ""
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$RepoRoot = Split-Path -Parent $PSCommandPath
$NativeRoot = Join-Path $RepoRoot "rcvulkand"
$BuildPath = Join-Path $NativeRoot $BuildDir
$SandboxRoot = Join-Path $RepoRoot ".sandbox"
$SandboxDll = Join-Path $SandboxRoot "rcvulkand\librcvulkand.dll"
$NativeDll = Join-Path $BuildPath "librcvulkand.dll"
$Gradle = Join-Path $RepoRoot "gradlew.bat"

function Write-Step {
    param([string]$Message)
    Write-Host ""
    Write-Host "==> $Message"
}

function Invoke-Tool {
    param(
        [string]$File,
        [string[]]$Arguments,
        [string]$WorkingDirectory
    )

    Write-Host ("PS {0}> {1} {2}" -f $WorkingDirectory, $File, ($Arguments -join " "))
    Push-Location $WorkingDirectory
    try {
        & $File @Arguments
        if ($LASTEXITCODE -ne 0) {
            throw "$File failed with exit code $LASTEXITCODE"
        }
    } finally {
        Pop-Location
    }
}

function Convert-ToCMakePath {
    param([string]$Path)
    return ([System.IO.Path]::GetFullPath($Path) -replace "\\", "/")
}

function Test-TinyGltfSource {
    param([string]$Path)
    return (Test-Path -LiteralPath (Join-Path $Path "CMakeLists.txt")) -and
        (Test-Path -LiteralPath (Join-Path $Path "tiny_gltf.h"))
}

function Resolve-TinyGltfSource {
    $defaultSource = Join-Path $BuildPath "_deps\tinygltf-src"

    if ($TinyGltfSource) {
        if (-not (Test-TinyGltfSource $TinyGltfSource)) {
            throw "Invalid TinyGLTF source directory passed with -TinyGltfSource: $TinyGltfSource"
        }
        return [System.IO.Path]::GetFullPath($TinyGltfSource)
    }

    if ($env:TINYGLTF_SOURCE_DIR) {
        if (-not (Test-TinyGltfSource $env:TINYGLTF_SOURCE_DIR)) {
            throw "Invalid TinyGLTF source directory from TINYGLTF_SOURCE_DIR: $env:TINYGLTF_SOURCE_DIR"
        }
        return [System.IO.Path]::GetFullPath($env:TINYGLTF_SOURCE_DIR)
    }

    if (Test-TinyGltfSource $defaultSource) {
        return [System.IO.Path]::GetFullPath($defaultSource)
    }

    if (Test-Path -LiteralPath $defaultSource) {
        throw "TinyGLTF directory exists but is not a valid source checkout: $defaultSource"
    }

    throw "Cannot find TinyGLTF source. Clone/provide it manually, then pass -TinyGltfSource <path>, set TINYGLTF_SOURCE_DIR, or place it at $defaultSource."
}

function Resolve-Slangc {
    if ($Slangc -and (Test-Path -LiteralPath $Slangc)) {
        return [System.IO.Path]::GetFullPath($Slangc)
    }

    if ($env:VULKAN_SDK) {
        $candidate = Join-Path $env:VULKAN_SDK "Bin\slangc.exe"
        if (Test-Path -LiteralPath $candidate) {
            return [System.IO.Path]::GetFullPath($candidate)
        }
    }

    $existingShim = Join-Path $BuildPath "slang-shim\lib\cmake\slang\slangConfig.cmake"
    if (Test-Path -LiteralPath $existingShim) {
        $match = Select-String -Path $existingShim -Pattern 'set\(SLANGC_EXECUTABLE "([^"]+)"' | Select-Object -First 1
        if ($match -and (Test-Path -LiteralPath $match.Matches[0].Groups[1].Value)) {
            return [System.IO.Path]::GetFullPath($match.Matches[0].Groups[1].Value)
        }
    }

    $command = Get-Command "slangc.exe" -ErrorAction SilentlyContinue
    if ($command) {
        return [System.IO.Path]::GetFullPath($command.Source)
    }

    throw "Cannot find slangc.exe. Pass -Slangc <path>, or set VULKAN_SDK."
}

function Write-NativePackageShims {
    $slangcPath = Convert-ToCMakePath (Resolve-Slangc)
    $slangDir = Join-Path $BuildPath "slang-shim\lib\cmake\slang"
    New-Item -ItemType Directory -Force -Path $slangDir | Out-Null
    Set-Content -Path (Join-Path $slangDir "slangConfig.cmake") -Encoding ASCII -Value @(
        "set(SLANGC_EXECUTABLE `"$slangcPath`" CACHE FILEPATH `"Slang compiler`")",
        "set(slang_FOUND TRUE)"
    )

    $tinySource = Resolve-TinyGltfSource

    $tinyBuild = Join-Path $BuildPath "_deps\tinygltf-shim-build"
    $tinyDir = Join-Path $BuildPath "tinygltf-shim\lib\cmake\TinyGLTF"
    New-Item -ItemType Directory -Force -Path $tinyDir | Out-Null
    New-Item -ItemType Directory -Force -Path $tinyBuild | Out-Null

    $tinySourceCmake = Convert-ToCMakePath $tinySource
    $tinyBuildCmake = Convert-ToCMakePath $tinyBuild
    Set-Content -Path (Join-Path $tinyDir "TinyGLTFConfig.cmake") -Encoding ASCII -Value @(
        "set(TINYGLTF_BUILD_LOADER_EXAMPLE OFF CACHE BOOL `"`" FORCE)",
        "set(TINYGLTF_BUILD_GL_EXAMPLES OFF CACHE BOOL `"`" FORCE)",
        "set(TINYGLTF_BUILD_VALIDATOR_EXAMPLE OFF CACHE BOOL `"`" FORCE)",
        "set(TINYGLTF_BUILD_BUILDER_EXAMPLE OFF CACHE BOOL `"`" FORCE)",
        "set(TINYGLTF_INSTALL OFF CACHE BOOL `"`" FORCE)",
        "set(BUILD_SHARED_LIBS OFF CACHE BOOL `"`" FORCE)",
        "",
        "add_subdirectory(",
        "  `"$tinySourceCmake`"",
        "  `"$tinyBuildCmake`"",
        ")",
        "",
        "if(TARGET tinygltf AND NOT TARGET tinygltf::tinygltf)",
        "  add_library(tinygltf::tinygltf ALIAS tinygltf)",
        "endif()",
        "",
        "set(TinyGLTF_FOUND TRUE)"
    )
}

function Test-CMakeCacheMatches {
    $cache = Join-Path $BuildPath "CMakeCache.txt"
    if (-not (Test-Path -LiteralPath $cache)) {
        return $false
    }

    $expectedSource = Convert-ToCMakePath $NativeRoot
    $expectedBuild = Convert-ToCMakePath $BuildPath
    $sourceLine = Select-String -Path $cache -Pattern "^CMAKE_HOME_DIRECTORY:INTERNAL=(.+)$" | Select-Object -First 1
    $buildLine = Select-String -Path $cache -Pattern "^CMAKE_CACHEFILE_DIR:INTERNAL=(.+)$" | Select-Object -First 1
    $typeLine = Select-String -Path $cache -Pattern "^CMAKE_BUILD_TYPE:[^=]+=(.*)$" | Select-Object -First 1

    if (-not $sourceLine -or -not $buildLine -or -not $typeLine) {
        return $false
    }

    $cacheSource = ($sourceLine.Matches[0].Groups[1].Value -replace "\\", "/").TrimEnd("/")
    $cacheBuild = ($buildLine.Matches[0].Groups[1].Value -replace "\\", "/").TrimEnd("/")

    $cacheBuildType = $typeLine.Matches[0].Groups[1].Value

    return ($cacheSource -ieq $expectedSource.TrimEnd("/") -and
        $cacheBuild -ieq $expectedBuild.TrimEnd("/") -and
        $cacheBuildType -ieq $BuildType)
}

if (-not (Test-Path -LiteralPath $Gradle)) {
    throw "Gradle wrapper not found: $Gradle"
}
if (-not (Test-Path -LiteralPath (Join-Path $NativeRoot "CMakeLists.txt"))) {
    throw "rcvulkand submodule is not initialized. Run: git submodule update --init --recursive"
}
if (-not (Test-Path -LiteralPath $MsysPrefix)) {
    throw "MSYS2 UCRT64 prefix not found: $MsysPrefix"
}

$cmakeExe = "cmake"
if (-not (Get-Command $cmakeExe -ErrorAction SilentlyContinue)) {
    throw "cmake was not found on PATH. Install CMake 4.1+ or add it to PATH."
}
$makeExe = Join-Path $MsysPrefix "bin\mingw32-make.exe"
$cxxExe = Join-Path $MsysPrefix "bin\c++.exe"
if (-not (Test-Path -LiteralPath $makeExe)) {
    throw "mingw32-make.exe not found: $makeExe"
}
if (-not (Test-Path -LiteralPath $cxxExe)) {
    throw "c++.exe not found: $cxxExe"
}

Write-Step "Preparing native CMake package shims"
Write-NativePackageShims

$needsConfigure = $FreshConfigure -or -not (Test-CMakeCacheMatches)
if ($needsConfigure) {
    Write-Step "Configuring rcvulkand"
    $prefixPath = @(
        (Convert-ToCMakePath $MsysPrefix),
        (Convert-ToCMakePath (Join-Path $BuildPath "slang-shim")),
        (Convert-ToCMakePath (Join-Path $BuildPath "tinygltf-shim"))
    ) -join ";"

    $configureArgs = @(
        "-S", ".",
        "-B", $BuildDir,
        "--fresh",
        "-G", "MinGW Makefiles",
        "-DCMAKE_MAKE_PROGRAM=$(Convert-ToCMakePath $makeExe)",
        "-DCMAKE_CXX_COMPILER=$(Convert-ToCMakePath $cxxExe)",
        "-DCMAKE_BUILD_TYPE=$BuildType",
        "-DCMAKE_PREFIX_PATH=$prefixPath"
    )
    Invoke-Tool $cmakeExe $configureArgs $NativeRoot
} else {
    Write-Step "Skipping CMake configure; cache already points at local rcvulkand"
}

Write-Step "Building rcvulkand.dll"
Invoke-Tool $cmakeExe @("--build", $BuildDir, "--target", "rcvulkand", "--", "-j$Jobs") $NativeRoot

if (-not (Test-Path -LiteralPath $NativeDll)) {
    throw "Native DLL was not produced: $NativeDll"
}

Write-Step "Building Robocode sandbox"
if ($FullBuild) {
    Invoke-Tool $Gradle @("--console=plain", "build", "-x", "test") $RepoRoot
} else {
    Invoke-Tool $Gradle @("--console=plain", ":robocode.content:assemble") $RepoRoot
}

if (-not (Test-Path -LiteralPath $SandboxDll)) {
    throw "Sandbox DLL was not copied: $SandboxDll"
}

Write-Step "Verifying copied DLL"
$nativeHash = (Get-FileHash -LiteralPath $NativeDll -Algorithm SHA256).Hash
$sandboxHash = (Get-FileHash -LiteralPath $SandboxDll -Algorithm SHA256).Hash
if ($nativeHash -ne $sandboxHash) {
    throw "Sandbox DLL hash does not match native build output."
}
Write-Host "Native DLL:  $NativeDll"
Write-Host "Sandbox DLL: $SandboxDll"
Write-Host "SHA256:      $sandboxHash"

Write-Step "Done"
Write-Host "Run with:"
Write-Host "  cd `"$SandboxRoot`""
Write-Host "  .\robocode-panama-vulkan.bat"

if ($Run) {
    Write-Step "Launching Robocode"
    Invoke-Tool (Join-Path $SandboxRoot "robocode-panama-vulkan.bat") @() $SandboxRoot
}
