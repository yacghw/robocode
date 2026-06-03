@rem
@rem Copyright (c) 2001-2025 Mathew A. Nelson and Robocode contributors
@rem All rights reserved. This program and the accompanying materials
@rem are made available under the terms of the Eclipse Public License v1.0
@rem which accompanies this distribution, and is available at
@rem https://robocode.sourceforge.io/license/epl-v10.html
@rem

@echo off

@rem ------------------------------------------------------
@rem Robocode (UI)
@rem ------------------------------------------------------

@rem Setup Java2D
call java2d.bat

if defined ROBOCODE_JAVA_HOME (
  set "JAVA_CMD=%ROBOCODE_JAVA_HOME%\bin\java.exe"
) else if exist "C:\Program Files\Java\jdk-11\bin\java.exe" (
  set "JAVA_CMD=C:\Program Files\Java\jdk-11\bin\java.exe"
  set "JAVA_MAJOR_VERSION=11"
) else (
  set "JAVA_CMD=java"
)

@rem Used for setting _JAVA_OPTIONS
call set_java_options.bat

if not %ERRORLEVEL%==100 (
  @rem Run Robocode
  "%JAVA_CMD%" ^
    -cp "libs/*" ^
    -Xmx512M ^
    -XX:+IgnoreUnrecognizedVMOptions ^
    "--add-opens=java.base/sun.net.www.protocol.jar=ALL-UNNAMED" ^
    "--add-opens=java.base/java.lang.reflect=ALL-UNNAMED" ^
    "--add-opens=java.desktop/javax.swing.text=ALL-UNNAMED" ^
    "--add-opens=java.desktop/sun.awt=ALL-UNNAMED" ^
    %ROBOCODE_JAVA_OPTS% ^
    robocode.Robocode %*
)
