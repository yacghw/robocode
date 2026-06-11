@rem
@rem Robocode launcher for the experimental Panama + rcvulkand readback path.
@rem Requires JDK 21 or newer and a built rcvulkand DLL.
@rem

@echo off

@rem Setup Java2D
call java2d.bat

if defined ROBOCODE_JAVA_HOME (
  set "JAVA_CMD=%ROBOCODE_JAVA_HOME%\bin\java.exe"
) else if exist "C:\Program Files\Java\jdk-25\bin\java.exe" (
  set "JAVA_CMD=C:\Program Files\Java\jdk-25\bin\java.exe"
) else if exist "C:\Program Files\Eclipse Adoptium\jdk-25\bin\java.exe" (
  set "JAVA_CMD=C:\Program Files\Eclipse Adoptium\jdk-25\bin\java.exe"
) else if exist "C:\Program Files\Java\jdk-24\bin\java.exe" (
  set "JAVA_CMD=C:\Program Files\Java\jdk-24\bin\java.exe"
) else if exist "C:\Program Files\Eclipse Adoptium\jdk-24\bin\java.exe" (
  set "JAVA_CMD=C:\Program Files\Eclipse Adoptium\jdk-24\bin\java.exe"
) else if exist "C:\Program Files\Java\jdk-23\bin\java.exe" (
  set "JAVA_CMD=C:\Program Files\Java\jdk-23\bin\java.exe"
) else if exist "C:\Program Files\Eclipse Adoptium\jdk-23\bin\java.exe" (
  set "JAVA_CMD=C:\Program Files\Eclipse Adoptium\jdk-23\bin\java.exe"
) else if exist "C:\Program Files\Java\jdk-22\bin\java.exe" (
  set "JAVA_CMD=C:\Program Files\Java\jdk-22\bin\java.exe"
) else if exist "C:\Program Files\Eclipse Adoptium\jdk-22\bin\java.exe" (
  set "JAVA_CMD=C:\Program Files\Eclipse Adoptium\jdk-22\bin\java.exe"
) else if exist "C:\Program Files\Java\jdk-21\bin\java.exe" (
  set "JAVA_CMD=C:\Program Files\Java\jdk-21\bin\java.exe"
) else if exist "C:\Program Files\Eclipse Adoptium\jdk-21\bin\java.exe" (
  set "JAVA_CMD=C:\Program Files\Eclipse Adoptium\jdk-21\bin\java.exe"
) else (
  set "JAVA_CMD=java"
)

@rem Used for setting _JAVA_OPTIONS
call set_java_options.bat

set "RCVULKAND_RUNTIME=rcvulkand"
set "RCVULKAND_SOURCE_BUILD=..\rcvulkand\build-mingw"
set "RCVULKAND_SOURCE_BUILD_DEFAULT=..\rcvulkand\build-default"

if exist "%RCVULKAND_RUNTIME%\librcvulkand.dll" (
  set "RCVULKAND_DLL=%RCVULKAND_RUNTIME%\librcvulkand.dll"
  set "RCVULKAND_ASSET_ROOT=%RCVULKAND_RUNTIME%\armpincer"
) else if exist "%RCVULKAND_RUNTIME%\rcvulkand.dll" (
  set "RCVULKAND_DLL=%RCVULKAND_RUNTIME%\rcvulkand.dll"
  set "RCVULKAND_ASSET_ROOT=%RCVULKAND_RUNTIME%\armpincer"
) else if exist "%RCVULKAND_SOURCE_BUILD%\librcvulkand.dll" (
  set "RCVULKAND_DLL=%RCVULKAND_SOURCE_BUILD%\librcvulkand.dll"
  set "RCVULKAND_ASSET_ROOT=..\rcvulkand\armpincer"
) else if exist "%RCVULKAND_SOURCE_BUILD%\rcvulkand.dll" (
  set "RCVULKAND_DLL=%RCVULKAND_SOURCE_BUILD%\rcvulkand.dll"
  set "RCVULKAND_ASSET_ROOT=..\rcvulkand\armpincer"
) else if exist "%RCVULKAND_SOURCE_BUILD_DEFAULT%\librcvulkand.dll" (
  set "RCVULKAND_DLL=%RCVULKAND_SOURCE_BUILD_DEFAULT%\librcvulkand.dll"
  set "RCVULKAND_ASSET_ROOT=..\rcvulkand\armpincer"
) else if exist "%RCVULKAND_SOURCE_BUILD_DEFAULT%\rcvulkand.dll" (
  set "RCVULKAND_DLL=%RCVULKAND_SOURCE_BUILD_DEFAULT%\rcvulkand.dll"
  set "RCVULKAND_ASSET_ROOT=..\rcvulkand\armpincer"
) else (
  set "RCVULKAND_DLL=rcvulkand.dll"
  set "RCVULKAND_ASSET_ROOT=%RCVULKAND_RUNTIME%\armpincer"
)

set "PATH=C:\msys64\ucrt64\bin;%RCVULKAND_RUNTIME%;%RCVULKAND_SOURCE_BUILD%;%RCVULKAND_SOURCE_BUILD_DEFAULT%;%PATH%"

if not %ERRORLEVEL%==100 (
  "%JAVA_CMD%" ^
    -cp "libs/*" ^
    -Xmx512M ^
    -XX:+IgnoreUnrecognizedVMOptions ^
    "--enable-preview" ^
    "--enable-native-access=ALL-UNNAMED" ^
    "--add-opens=java.base/sun.net.www.protocol.jar=ALL-UNNAMED" ^
    "--add-opens=java.base/java.lang.reflect=ALL-UNNAMED" ^
    "--add-opens=java.desktop/javax.swing.text=ALL-UNNAMED" ^
    "--add-opens=java.desktop/sun.awt=ALL-UNNAMED" ^
    -Drender.pipeline.enabled=false ^
    -Drender.pipeline.panama.vulkan.enabled=true ^
    "-Drender.pipeline.panama.vulkan.library=%RCVULKAND_DLL%" ^
    "-Drender.pipeline.panama.vulkan.assetRoot=%RCVULKAND_ASSET_ROOT%" ^
    %ROBOCODE_JAVA_OPTS% ^
    robocode.Robocode %*
)
