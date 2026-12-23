plugins {
    java
    id("com.gradleup.shadow")
}

dependencies {
    // one jar to drop in plugins, the library and packetevents are inside
    implementation(project(":paper"))
    implementation("com.github.retrooper:packetevents-spigot:2.15.1")
    compileOnly("io.papermc.paper:paper-api:1.21.4-R0.1-SNAPSHOT")
    testImplementation(project(":core"))
    testImplementation("com.github.retrooper:packetevents-spigot:2.15.1")
    testImplementation("io.papermc.paper:paper-api:1.21.4-R0.1-SNAPSHOT")
    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.jar {
    archiveClassifier.set("plain")
}

tasks.shadowJar {
    archiveBaseName.set("DisplayMotionMCP")
    archiveClassifier.set("")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    // own copies, so it never clashes with the DisplayMotion or packetevents plugin on the same server
    relocate("com.github.retrooper.packetevents", "org.jan1k.displaymotion.mcp.libs.packetevents.api")
    relocate("io.github.retrooper.packetevents", "org.jan1k.displaymotion.mcp.libs.packetevents.impl")
    relocate("net.kyori.adventure.nbt", "org.jan1k.displaymotion.mcp.libs.adventure.nbt")
    relocate("org.jan1k.displaymotion", "org.jan1k.displaymotion.mcp.libs.motion") {
        exclude("org.jan1k.displaymotion.mcp.**")
    }
    from("LICENSE") {
        into("META-INF")
    }
}

tasks.assemble {
    dependsOn(tasks.shadowJar)
}

tasks.processResources {
    inputs.property("version", project.version)
    filesMatching("plugin.yml") {
        expand("version" to project.version)
    }
}

tasks.compileJava {
    options.release.set(21)
}

tasks.test {
    useJUnitPlatform()
}
