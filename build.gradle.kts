plugins {
    java
    id("com.gradleup.shadow") version "8.3.5"
    id("xyz.jpenilla.run-paper") version "3.1.0"
}

group = "dev.vectorguard"
version = "1.9.6"

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
    }
    withSourcesJar()
}

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://repo.codemc.io/repository/maven-releases/")
    maven("https://repo.extendedclip.com/releases/")
}

// The Velocity companion is built against Velocity's API (Java 25 class files) in its own source set,
// so the Paper plugin itself still targets Java 21.
val velocity: SourceSet by sourceSets.creating {
    java.srcDir("src/velocity/java")
    compileClasspath += sourceSets.main.get().output
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:1.21.4-R0.1-SNAPSHOT")
    compileOnly("net.md-5:bungeecord-api:1.21-R0.3")
    "velocityCompileOnly"("com.velocitypowered:velocity-api:4.4.1")
    implementation("com.github.retrooper:packetevents-spigot:2.15.0")
    compileOnly("me.clip:placeholderapi:2.11.6")
    testImplementation("io.papermc.paper:paper-api:1.21.4-R0.1-SNAPSHOT")
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(21)
}

tasks.named<JavaCompile>("compileVelocityJava") {
    javaCompiler.set(javaToolchains.compilerFor { languageVersion.set(JavaLanguageVersion.of(25)) })
    options.release.set(25)
    // Velocity's API jar ships an annotation processor; velocity-plugin.json is written by hand.
    options.compilerArgs.add("-proc:none")
}

tasks {
    withType<Jar>().configureEach {
        from("LICENSE") { into("META-INF/VectorGuard") }
    }
    test {
        useJUnitPlatform()
    }
    named<org.gradle.language.jvm.tasks.ProcessResources>("processResources") {
        filesMatching(listOf("plugin.yml", "bungee.yml", "velocity-plugin.json")) {
            expand("version" to project.version)
        }
    }

    runServer {
        javaLauncher.set(project.javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(25))
        })
        minecraftVersion(providers.gradleProperty("paperVersion").getOrElse("26.2"))
    }

    register<JavaExec>("runClientLauncher") {
        group = "application"
        description = "Launches local Minecraft client handler for quick testing."
        classpath = sourceSets.main.get().runtimeClasspath
        mainClass.set("dev.vectorguard.dev.ClientLauncher")
    }

    named<Jar>("jar") {
        archiveClassifier.set("dev")
    }

    named<com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar>("shadowJar") {
        archiveClassifier.set("")
        from(velocity.output)
        mergeServiceFiles()
    }

    build {
        dependsOn(shadowJar)
    }
}
