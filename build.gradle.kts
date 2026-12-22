plugins {
    id("com.gradleup.shadow") version "9.6.1" apply false
}

allprojects {
    // jitpack serves the modules as com.github.Jan1k1.displaymotion:<module>
    group = if (System.getenv("JITPACK") == "true") "com.github.Jan1k1.displaymotion" else "org.jan1k"
    version = if (System.getenv("JITPACK") == "true") System.getenv("VERSION") ?: "0.6.0" else "0.6.0"
}

subprojects {
    repositories {
        mavenCentral()
        maven(url = "https://repo.papermc.io/repository/maven-public/") {
            name = "papermc"
        }
        maven(url = "https://repo.codemc.io/repository/maven-releases/") {
            name = "codemc"
        }
    }

    plugins.withType<JavaPlugin> {
        extensions.configure<JavaPluginExtension> {
            toolchain.languageVersion.set(JavaLanguageVersion.of(25))
        }

        dependencies {
            "testImplementation"(platform("org.junit:junit-bom:5.10.0"))
            "testImplementation"("org.junit.jupiter:junit-jupiter")
            "testRuntimeOnly"("org.junit.platform:junit-platform-launcher")
        }

        tasks.withType<Test>().configureEach {
            useJUnitPlatform()
        }
    }

    plugins.withType<MavenPublishPlugin> {
        extensions.configure<JavaPluginExtension> {
            withSourcesJar()
            withJavadocJar()
        }

        tasks.withType<Javadoc>().configureEach {
            (options as StandardJavadocDocletOptions).addBooleanOption("Xdoclint:all,-missing", true)
        }

        val tagsHere = providers.exec { commandLine("git", "tag", "--points-at", "HEAD") }.standardOutput.asText
        tasks.withType<PublishToMavenRepository>().configureEach {
            val releaseTag = "v${project.version}"
            onlyIf("only a commit tagged $releaseTag is published") { releaseTag in tagsHere.get().lines() }
        }

        extensions.configure<PublishingExtension> {
            repositories {
                // codemc gives every user an own repo. jenkins sets ORG_GRADLE_PROJECT_codemcUsername and codemcPassword
                maven(url = "https://repo.codemc.io/repository/jan1k1/") {
                    name = "codemc"
                    credentials(PasswordCredentials::class)
                }
            }

            publications.withType<MavenPublication>().configureEach {
                pom {
                    url.set("https://github.com/Jan1k1/displaymotion")
                    scm {
                        url.set("https://github.com/Jan1k1/displaymotion")
                        connection.set("scm:git:https://github.com/Jan1k1/displaymotion.git")
                    }
                    developers {
                        developer {
                            id.set("Jan1k1")
                            name.set("Jan1k1")
                        }
                    }
                }
            }
        }
    }
}
