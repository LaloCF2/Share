import org.jetbrains.kotlin.gradle.dsl.JvmTarget
plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android { namespace = "com.lalocf.finge"; compileSdk = 35; defaultConfig { applicationId = "com.lalocf.finge"; minSdk = 31; targetSdk = 35; versionCode = 1; versionName = "1" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    // Habla con el mismo código de Bluetooth que usa la app
    sourceSets["main"].java.srcDir(layout.buildDirectory.dir("copia")) }
val copia by tasks.registering(Copy::class) { from(rootProject.file("app/src/main/java/com/lalocf/zas/EnlaceBle.kt")); into(layout.buildDirectory.dir("copia")) }
tasks.named("preBuild") { dependsOn(copia) }
kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }
dependencies { implementation(project(":core")) }
