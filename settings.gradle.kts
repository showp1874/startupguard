pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // 与已成功编译的 HyperCeiler 工程一致：Xposed API 只在这里发布
        maven("https://api.xposed.info")
    }
}

rootProject.name = "StartupGuard"
include(":app")
