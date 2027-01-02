plugins { kotlin("jvm") version "2.0.21"; kotlin("plugin.serialization") version "2.0.21" }
val app = "/home/user/touch_recipe/app/src"
kotlin { jvmToolchain(21) }
sourceSets["main"].kotlin.srcDirs("$app/main/java/com/mundymorning/touchrecipe/shop", "$app/main/java/com/mundymorning/touchrecipe/core", "src")
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach { exclude { f -> !f.isDirectory && "/shop/" in f.file.path && f.file.name !in setOf("GroceryCore.kt", "Smart.kt", "AisleWords.kt", "PlannerRules.kt", "Suggest.kt") } }
dependencies { implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3"); implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0"); implementation("org.jsoup:jsoup:1.18.3") }
tasks.register<JavaExec>("fuzz") { classpath = sourceSets["main"].runtimeClasspath; mainClass.set("FuzzKt"); args = (project.findProperty("a") as String? ?: "1 200000").split(" ") }
