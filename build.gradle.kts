plugins {
    kotlin("jvm") version "2.4.10"
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.10"
    id("org.jetbrains.compose") version "1.11.1"
}
dependencies {
    implementation(compose.desktop.currentOs)
    implementation("top.yukonga.miuix.kmp:miuix-ui:0.9.3")
}
compose.desktop {
    application {
        mainClass = "MainKt"
        nativeDistributions {
            outputBaseDir.set(project.layout.buildDirectory.dir("desktop"))
            windows { iconFile.set(project.file("src/main/resources/AnyCam.ico")) }
            packageName = "AnyCam"
            packageVersion = "1.3.0"
            modules("java.desktop", "java.logging", "jdk.unsupported")
        }
    }
}


tasks.matching { it.name == "createDistributable" }.configureEach {
    doLast {
        copy {
            from("AnyCam.properties", "使用说明.txt")
            into(layout.buildDirectory.dir("desktop/main/app/AnyCam"))
        }
    }
}

tasks.register<Zip>("shareZip") {
    dependsOn("createDistributable")
    archiveFileName.set("AnyCam-Desktop-1.3.0-Windows-x64-Lite.zip")
    destinationDirectory.set(layout.projectDirectory.dir("dist"))
    into("AnyCam") {
        from(layout.buildDirectory.dir("desktop/main/app/AnyCam")) {
            include("AnyCam.exe", "app/**", "runtime/**")
        }
        from("share")
        from("使用说明.txt")
    }
}

tasks.processResources { exclude("**/__pycache__/**", "**/*.pyc") }
