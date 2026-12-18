pluginManagement {
    val local = java.util.Properties()
    file("local.properties").takeIf { it.exists() }?.inputStream()?.use { local.load(it) }
    local.getProperty("build.proxyPort")?.let { port ->
        for (scheme in listOf("http","https")) {
            System.setProperty("$scheme.proxyHost", "127.0.0.1")
            System.setProperty("$scheme.proxyPort", port)
        }
    }
    repositories {
        google { content { includeGroupByRegex("com\\.android.*"); includeGroupByRegex("androidx.*"); includeGroupByRegex("com\\.google\\.testing.*") } }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google { content { includeGroupByRegex("com\\.android.*"); includeGroupByRegex("androidx.*"); includeGroupByRegex("com\\.google\\.testing.*") } }
        mavenCentral()
    }
}
rootProject.name = "BarRoute"
include(":core-engine", ":core-network", ":core-data", ":app")
