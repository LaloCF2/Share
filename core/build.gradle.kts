plugins { id("org.jetbrains.kotlin.jvm") }
kotlin { jvmToolchain(17) }
sourceSets { test { kotlin.srcDir("src/prueba/kotlin") } }

/** Un solo archivo que corre en cualquier computadora con Java: lo usan las pruebas. */
val compa by tasks.registering(Jar::class) {
    archiveFileName = "zas-compa.jar"; duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    manifest { attributes("Main-Class" to "com.lalocf.zas.core.Compa") }
    from(sourceSets.main.get().output); dependsOn(configurations.runtimeClasspath)
    from({ configurations.runtimeClasspath.get().map { zipTree(it) } })
}
val probar by tasks.registering(JavaExec::class) { classpath = sourceSets.test.get().runtimeClasspath; mainClass = "PruebasKt"; jvmArgs("-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8") }
