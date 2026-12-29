pluginManagement {
    repositories {
        mavenCentral()
        google()
        gradlePluginPortal()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "0.9.0"
}

rootProject.name = "kromium"

include(":kromium-core")
include(":kromium-api")
include(":kromium-compose")
include(":kromium-swing")
include(":kromium-awt")
include(":kromium-javafx")
include(":kromium-swt")
include(":kromium-provider-jcef")

include(":samples:kromium-sample-compose")
include(":samples:kromium-sample-swing")
include(":samples:kromium-sample-swt")
include(":samples:kromium-sample-awt")
include(":samples:kromium-sample-javafx")
