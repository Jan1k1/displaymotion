plugins {
    `java-library`
    `maven-publish`
}

dependencies {
    api(project(":core"))
    compileOnly("io.papermc.paper:paper-api:1.21.4-R0.1-SNAPSHOT")
    compileOnly("com.github.retrooper:packetevents-spigot:2.14.0")
    compileOnly("io.netty:netty-transport:4.1.72.Final")
    testImplementation("io.papermc.paper:paper-api:1.21.4-R0.1-SNAPSHOT")
    testImplementation("com.github.retrooper:packetevents-spigot:2.14.0")
    testImplementation("io.netty:netty-all:4.1.72.Final")
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            artifactId = "displaymotion-paper"
            from(components["java"])
            pom {
                name.set("displaymotion-paper")
                description.set("Animate vanilla item, block and text displays on Paper with packets through PacketEvents")
                licenses {
                    license {
                        name.set("GNU General Public License v3.0")
                        url.set("https://www.gnu.org/licenses/gpl-3.0.html")
                    }
                }
            }
        }
    }
}

tasks.compileJava {
    options.release.set(21)
}
