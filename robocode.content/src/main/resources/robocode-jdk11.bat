@rem
@rem Robocode (UI) launcher pinned to the local JDK 11 installation.
@rem Useful for comparing performance against Java 21.
@rem

@echo off

call java2d.bat

set "JAVA_EXE=C:\Program Files\Java\jdk-11\bin\java.exe"

if not exist "%JAVA_EXE%" (
  echo JDK 11 was not found at "%JAVA_EXE%".
  echo Edit robocode-jdk11.bat to point JAVA_EXE to your JDK 11 java.exe.
  exit /b 1
)

echo Robocode is running on JDK 11
"%JAVA_EXE%" ^
  -cp "libs/*" ^
  -Xmx512M ^
  -XX:+IgnoreUnrecognizedVMOptions ^
  "--add-opens=java.base/sun.net.www.protocol.jar=ALL-UNNAMED" ^
  "--add-opens=java.base/java.lang.reflect=ALL-UNNAMED" ^
  "--add-opens=java.desktop/javax.swing.text=ALL-UNNAMED" ^
  "--add-opens=java.desktop/sun.awt=ALL-UNNAMED" ^
  robocode.Robocode %*
