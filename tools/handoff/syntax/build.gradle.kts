plugins { kotlin("jvm") version "2.0.21"; kotlin("plugin.serialization") version "2.0.21" }
kotlin { jvmToolchain(21) }
val which = property("which").toString()
layout.buildDirectory.set(file("build-$which"))
sourceSets["main"].kotlin.srcDir("$which/app/src/main/java")
dependencies { implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3"); implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0"); implementation("org.jsoup:jsoup:1.18.3") }
