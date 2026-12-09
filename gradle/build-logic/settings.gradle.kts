dependencyResolutionManagement {
    @Suppress("UnstableApiUsage")
    repositories {
        google()
        maven(url = "https://repo1.maven.org/maven2")
        mavenCentral()
        gradlePluginPortal()
    }
    versionCatalogs {
        create("libs") {
            from(files("../libs.versions.toml"))
        }
        create("mihonx") {
            from(files("../mihon.versions.toml"))
        }
    }
}

rootProject.name = "build-logic"
