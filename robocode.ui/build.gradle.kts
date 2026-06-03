plugins {
    id("net.sf.robocode.java-conventions")
    `java-library`
    alias(libs.plugins.protobuf)
}

dependencies {
    implementation(project(":robocode.api"))
    implementation(project(":robocode.core"))
    implementation(project(":robocode.battle"))
    runtimeOnly(project(":robocode.sound"))
    implementation(libs.picocontainer)
    implementation(libs.protobuf.java)
    implementation(libs.grpc.netty.shaded)
    implementation(libs.grpc.protobuf)
    implementation(libs.grpc.stub)
    compileOnly(libs.javax.annotation)
}

protobuf {
    protoc {
        artifact = "com.google.protobuf:protoc:${libs.versions.protobuf.asProvider().get()}"
    }
    plugins {
        create("grpc") {
            artifact = "io.grpc:protoc-gen-grpc-java:${libs.versions.grpc.get()}"
        }
    }
    generateProtoTasks {
        all().forEach { task ->
            task.plugins {
                create("grpc")
            }
        }
    }
}

description = "Robocode UI"

java {
    withJavadocJar()
    withSourcesJar()
}

tasks {
    named("extractIncludeProto") {
        dependsOn(":robocode.core:copyVersion")
    }

    javadoc {
        source = sourceSets["main"].java
        include("net/sf/robocode/ui/Module.java")
    }

    jar {
        dependsOn(javadoc)
    }
}
