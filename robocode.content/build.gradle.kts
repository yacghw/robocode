plugins {
    id("net.sf.robocode.java-conventions")
    `java-library`
}

description = "Robocode Content"

dependencies {
    runtimeOnly(libs.eclipse.jdt)

    // Robocode supports Kotlin out of the box
    runtimeOnly(libs.kotlin.stdlib)

    // BCEL is required for Codesize
    runtimeOnly(libs.bcel)

    runtimeOnly(libs.picocontainer)

    // Runtime dependencies needed by robocode.ui's render-frame gRPC client.
    runtimeOnly(libs.protobuf.java)
    runtimeOnly(libs.grpc.netty.shaded)
    runtimeOnly(libs.grpc.protobuf)
    runtimeOnly(libs.grpc.stub)
    runtimeOnly(libs.javax.annotation)
}

tasks {
    val copyContent by registering(Copy::class) {
        from("src/main/resources") {
            include("**/*.*")
        }
        from("../") {
            include("versions.md")
        }
        into("../.sandbox")
    }

    val copyExternalLibs by registering(Copy::class) {
        from({
            configurations.runtimeClasspath.get().filter { it.name.endsWith("jar") }.map { it }
        })
        into("../.sandbox/libs")
    }

    val copyRcvulkandRuntime by registering(Copy::class) {
        val rendererRoot = project.layout.projectDirectory.dir("../rcvulkand")
        val nativeDirs = listOf(
            "build",
            "build/Debug",
            "build/Release",
            "build-mingw",
            "build-mingw/Debug",
            "build-mingw/Release",
            "build-default",
            "build-default/Debug",
            "build-default/Release"
        )

        nativeDirs.forEach { nativeDir ->
            from(rendererRoot.dir(nativeDir)) {
                include("rcvulkand.dll", "librcvulkand.dll")
            }
        }
        from(rendererRoot) {
            include("armpincer/**", "shaders/**")
        }
        from(project(":robocode.ui").layout.projectDirectory.dir("src/main/resources/net/sf/robocode/ui/images/ground/blue_metal")) {
            include("blue_metal_*.png")
            into("ground/blue_metal")
        }
        into("../.sandbox/rcvulkand")
    }

    val copyRcvulkandWorkingDirectoryShaders by registering(Copy::class) {
        val rendererRoot = project.layout.projectDirectory.dir("../rcvulkand")

        from(rendererRoot.dir("shaders")) {
            include("*.slang", "*.spv")
        }
        into("../.sandbox/shaders")
    }

    val copyCompilers by registering(Copy::class) {
        from({
            configurations.runtimeClasspath.get().filter {
                it.name.endsWith("jar") &&
                        (it.name.contains("eclipse") || (it.name.startsWith("ecj")))
            }.map { it }
        })
        into("../.sandbox/compilers")
    }

    val copyRobocodeApiLib by registering(Copy::class) {
        dependsOn(project(":robocode.api").tasks.named("jar"))

        from(
            project(":robocode.api").fileTree("build/libs").matching {
                include("robocode.jar")
            }
        )
        into("../.sandbox/libs") // Copy to the target directory
    }

    val copyRobocodeBattleLib by registering(Copy::class) {
        dependsOn(project(":robocode.battle").tasks.named("jar"))

        from(
            project(":robocode.battle").fileTree("build/libs").matching {
                include("robocode.battle-*.jar")
                exclude("robocode.battle-*-javadoc.jar", "robocode.battle-*-sources.jar")
            }
        )
        into("../.sandbox/libs") // Copy to the target directory
    }

    val copyRobocodeCoreLib by registering(Copy::class) {
        dependsOn(project(":robocode.core").tasks.named("jar"))

        from(
            project(":robocode.core").fileTree("build/libs").matching {
                include("robocode.core-*.jar")
            }
        )
        into("../.sandbox/libs") // Copy to the target directory
    }

    val copyRobocodeHostLib by registering(Copy::class) {
        dependsOn(project(":robocode.host").tasks.named("jar"))

        from(
            project(":robocode.host").fileTree("build/libs").matching {
                include("robocode.host-*.jar")
            }
        )
        into("../.sandbox/libs") // Copy to the target directory
    }

    val copyRobocodeRepositoryLib by registering(Copy::class) {
        dependsOn(project(":robocode.repository").tasks.named("jar"))

        from(
            project(":robocode.repository").fileTree("build/libs").matching {
                include("robocode.repository-*.jar")
            }
        )
        into("../.sandbox/libs") // Copy to the target directory
    }

    val copyRobocodeSoundLib by registering(Copy::class) {
        dependsOn(project(":robocode.sound").tasks.named("jar"))

        from(
            project(":robocode.sound").fileTree("build/libs").matching {
                include("robocode.sound-*.jar")
            }
        )
        into("../.sandbox/libs") // Copy to the target directory
    }

    val copyRobocodeUiLib by registering(Copy::class) {
        dependsOn(project(":robocode.ui").tasks.named("jar"))

        from(
            project(":robocode.ui").fileTree("build/libs").matching {
                include("robocode.ui-*.jar")
            }
        )
        into("../.sandbox/libs") // Copy to the target directory
    }

    val copyRobocodeUiEditorLib by registering(Copy::class) {
        dependsOn(project(":robocode.ui.editor").tasks.named("jar"))

        from(
            project(":robocode.ui.editor").fileTree("build/libs").matching {
                include("robocode.ui.editor-*.jar")
            }
        )
        into("../.sandbox/libs") // Copy to the target directory
    }

    assemble {
        dependsOn(copyRobocodeApiLib)
        dependsOn(copyRobocodeBattleLib)
        dependsOn(copyRobocodeCoreLib)
        dependsOn(copyRobocodeHostLib)
        dependsOn(copyRobocodeRepositoryLib)
        dependsOn(copyRobocodeSoundLib)
        dependsOn(copyRobocodeUiLib)
        dependsOn(copyRobocodeUiEditorLib)

        dependsOn(project(":robocode.samples").tasks.named("copyContent"))
        dependsOn(project(":robocode.samples").tasks.named("copyRobotClasses"))

        dependsOn(copyContent)
        dependsOn(copyExternalLibs)
        dependsOn(copyRcvulkandRuntime)
        dependsOn(copyRcvulkandWorkingDirectoryShaders)
        dependsOn(copyCompilers)
    }

    publishMavenJavaPublicationToSonatypeRepository {
        enabled = false
    }
}
