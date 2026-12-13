pluginManagement {
    // Resolve the implementations directly. A missing plugin marker must not
    // prevent Gradle from loading an otherwise available compiler plugin.
    val kotlinVersion = "2.4.20"
    resolutionStrategy {
        eachPlugin {
            when (requested.id.id) {
                "org.jetbrains.kotlin.plugin.compose" ->
                    useModule("org.jetbrains.kotlin:compose-compiler-gradle-plugin:$kotlinVersion")
                "org.jetbrains.kotlin.plugin.serialization" ->
                    useModule("org.jetbrains.kotlin:kotlin-serialization:$kotlinVersion")
            }
        }
    }

    repositories {
        google {
            content {
                includeGroupByRegex("""com\.android(\..*)?""")
                includeGroupByRegex("""androidx\..*""")
            }
        }
        if (providers.gradleProperty("glyphworks.useCentralMirror").orNull == "true") {
            maven("https://maven-central.storage-download.googleapis.com/maven2/")
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        // The compiler and its runtime libraries come from Central too.
        google {
            content { excludeGroupByRegex("""org\.jetbrains(\..*)?""") }
        }
        if (providers.gradleProperty("glyphworks.useCentralMirror").orNull == "true") {
            maven("https://maven-central.storage-download.googleapis.com/maven2/")
        }
        mavenCentral()
    }
}

rootProject.name = "glyphworks"
include(":app")
