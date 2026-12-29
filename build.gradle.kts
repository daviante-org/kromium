import com.vanniktech.maven.publish.MavenPublishBaseExtension

plugins {
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.compose.multiplatform) apply false
    alias(libs.plugins.compose.compiler) apply false
    alias(libs.plugins.vanniktech.maven.publish) apply false
    id("org.sonarqube") version "7.5.0.8588"
}

sonar {
    properties {
        property("sonar.projectKey", "daviante-org_kromium")
        property("sonar.organization", "daviante-org")
        property("sonar.coverage.jacoco.xmlReportPaths", "**/build/reports/jacoco/test/jacocoTestReport.xml")
    }
}

allprojects {
    group = "org.daviante.kromium"
    version = (project.findProperty("version") as? String) ?: "0.1.0-SNAPSHOT"

    repositories {
        mavenCentral()
        google()
    }
}

subprojects {
    val subproject = this
    if (subproject.path.startsWith(":samples")) {
        afterEvaluate {
            extensions.findByName("sonar")?.let { ext ->
                try {
                    ext::class.java.getMethod("setSkipProject", Boolean::class.javaPrimitiveType).invoke(ext, true)
                } catch (_: Throwable) {
                    try {
                        ext::class.java.getMethod("setIsSkipProject", Boolean::class.javaPrimitiveType).invoke(ext, true)
                    } catch (_: Throwable) {}
                }
            }
        }
    } else {
        apply(plugin = "com.vanniktech.maven.publish")

        extensions.configure<MavenPublishBaseExtension> {
            publishToMavenCentral(automaticRelease = true)
            signAllPublications()

            coordinates(group.toString(), subproject.name, version.toString())

            pom {
                name.set(subproject.name)
                description.set("Kromium - Cross-platform Modern Chromium Engine & Desktop UI Framework for Kotlin and Java")
                inceptionYear.set("2025")
                url.set("https://github.com/daviante-org/kromium")
                licenses {
                    license {
                        name.set("Apache-2.0")
                        url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                        distribution.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                    }
                }
                developers {
                    developer {
                        id.set("daviante")
                        name.set("Daviante")
                        url.set("https://github.com/daviante-org")
                    }
                }
                scm {
                    url.set("https://github.com/daviante-org/kromium")
                    connection.set("scm:git:git://github.com/daviante-org/kromium.git")
                    developerConnection.set("scm:git:ssh://git@github.com/daviante-org/kromium.git")
                }
            }
        }

        plugins.withId("org.jetbrains.kotlin.jvm") {
            apply(plugin = "jacoco")

            tasks.withType<Test> {
                finalizedBy(tasks.matching { it.name == "jacocoTestReport" })
            }

            tasks.withType<JacocoReport> {
                reports {
                    xml.required.set(true)
                    html.required.set(false)
                    csv.required.set(false)
                }
            }
        }

        plugins.withId("org.jetbrains.kotlin.multiplatform") {
            apply(plugin = "jacoco")

            val jvmTestTask = tasks.matching { it.name == "jvmTest" }
            val jacocoReport = tasks.register<JacocoReport>("jacocoTestReport") {
                dependsOn(jvmTestTask)
                executionData.setFrom(layout.buildDirectory.file("jacoco/jvmTest.exec"))
                classDirectories.setFrom(layout.buildDirectory.dir("classes/kotlin/jvm/main"))
                sourceDirectories.setFrom(files("src/jvmMain/kotlin", "src/commonMain/kotlin"))
                reports {
                    xml.required.set(true)
                    xml.outputLocation.set(layout.buildDirectory.file("reports/jacoco/test/jacocoTestReport.xml"))
                    html.required.set(false)
                    csv.required.set(false)
                }
            }

            jvmTestTask.configureEach {
                finalizedBy(jacocoReport)
            }
        }
    }
}
