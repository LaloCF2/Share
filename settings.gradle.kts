pluginManagement { repositories { google(); maven("https://maven-central.storage-download.googleapis.com/maven2/"); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories { google(); maven("https://maven-central.storage-download.googleapis.com/maven2/"); mavenCentral() } }
rootProject.name = "Zas"
include(":core")
// La Mac que compila el iPhone solo necesita el motor, no Android
if (System.getenv("SOLO_MOTOR") == null) include(":app")
// Un iPhone de mentira, solo para probar el lado de Android
if (System.getenv("FINGE") != null) { include(":finge"); project(":finge").projectDir = file("pruebas/finge") }
