import net.neoforged.moddevgradle.dsl.RunModel
import org.gradle.jvm.toolchain.JavaToolchainService
import org.gradle.jvm.toolchain.JvmVendorSpec
import org.slf4j.event.Level

plugins {
    id("idea")
    id("maven-publish")
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.modDevGradle)
    alias(libs.plugins.minotaur)
    alias(libs.plugins.curseforgegradle)
}

val modId = "mo_chests"
val modSlug = "mo-chests"
val modName = "Mo’ Chests"
version = "1.1.0"
group = "concerrox.mochests"
base.archivesName = "mo-chests-neoforge-${libs.versions.minecraft.get()}"

java.toolchain.languageVersion = JavaLanguageVersion.of(21)
// The hot swap agent arguments below are JetBrains JDK specific, so pin the toolchain vendor.
java.toolchain.vendor = JvmVendorSpec.JETBRAINS
sourceSets.main.get().resources { srcDir("src/generated/resources") }

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
}

neoForge {

    version = libs.versions.neoForge.get()

    parchment {
        minecraftVersion = libs.versions.minecraft.get()
        mappingsVersion = libs.versions.parchment.get()
    }

    mods {
        create(modId) {
            sourceSet(sourceSets.main.get())
        }
    }

    runs {
        create("client", Action<RunModel> {
            client()
        })
        create("server", Action<RunModel> {
            server()
        })
        create("data", Action<RunModel> {
            data()
            programArguments.addAll(
                "--mod", modId, "--all",
                "--output", file("src/generated/resources/").absolutePath,
                "--existing", file("src/main/resources/").absolutePath,
            )
        })
        configureEach {
            systemProperty("forge.logging.markers", "REGISTRIES")
            systemProperty("terminal.ansi", "true")

            val hotSwapAgentPath =
                "D:/Packages/gradle/jdks/jetbrains_s_r_o_-21-amd64-windows.2/lib/hotswap/hotswap-agent-core.jar"
            if (file(hotSwapAgentPath).exists()) {
                jvmArgument("-XX:+AllowEnhancedClassRedefinition")
                jvmArgument("-XX:HotswapAgent=external")
                jvmArgument("-javaagent:$hotSwapAgentPath=disablePlugin=log4j2,disablePlugin=proxy")
            }
            logLevel = Level.DEBUG
        }
    }

}

// ModDevGradle forwards only the language version to the run tasks, so pin their launcher as well.
// Without this, the hot swap arguments above reach a JVM that rejects them.
val runsJavaLauncher = the<JavaToolchainService>().launcherFor {
    languageVersion = JavaLanguageVersion.of(21)
    vendor = JvmVendorSpec.JETBRAINS
}
tasks.withType<JavaExec>().configureEach {
    javaLauncher = runsJavaLauncher
}

val localRuntime by configurations.creating
configurations {
    runtimeClasspath.get().extendsFrom(localRuntime)
}

repositories {
    mavenCentral()
    maven("https://thedarkcolour.github.io/KotlinForForge") // Kotlin for Forge
    maven("https://maven.terraformersmc.com") // EMI
    maven("https://api.modrinth.com/maven") // Kotlin for Forge (Runtime), Carry On
    maven("https://maven.firstdark.dev/snapshots") // LDLib 2
}

fun Provider<MinimalExternalModuleDependency>.get(variant: String): String = get().toString() + ":$variant"
val Provider<MinimalExternalModuleDependency>.all get() = get("all")

dependencies {
    jarJar(libs.kotlinForForge.runtime)
    localRuntime(libs.kotlinForForge.neoForge)
    localRuntime(libs.emi.neoForge)
    localRuntime(libs.carryOn)

    implementation(libs.lowDragLib2.all) { isTransitive = false }
    compileOnly(libs.taffy)
    localRuntime(libs.taffy)
}

val generateModMetadata = tasks.register<ProcessResources>("generateModMetadata") {
    val replaceProperties = mapOf(
        "minecraft_version" to libs.versions.minecraft.get(),
        "minecraft_version_range" to "[${libs.versions.minecraft.get()},)",
        "neo_version" to "[21.1,)",
        "loader_version_range" to "[4,)",
        "mod_id" to modId,
        "mod_slug" to modSlug,
        "mod_name" to modName,
        "mod_license" to "MIT",
        "mod_version" to version,
        "mod_authors" to "ConcerroX",
        "mod_description" to "This mod added more chests to Minecraft!",
        "kff_version_range" to "[${libs.kotlinForForge.neoForge.get().version},)",
        "ldlib2_version_range" to "[${libs.lowDragLib2.get().version},)",
    )
    inputs.properties(replaceProperties)
    expand(replaceProperties)
    from("src/main/templates")
    into("build/generated/sources/modMetadata")
    filesMatching("$modId.mixins.json") { expand(replaceProperties) }
}

sourceSets.main.get().resources.srcDir(generateModMetadata)
neoForge.ideSyncTask(generateModMetadata)

idea {
    module {
        isDownloadSources = true
        isDownloadJavadoc = true
    }
}

configure<PublishingExtension> {
    publications {
        register<MavenPublication>("mavenJava") {
            from(components["java"])
            artifactId = modId
        }
    }
    repositories {
        maven {
            url = uri(File(project.projectDir, "repo"))
        }
    }
}

tasks.build {
    dependsOn(tasks.publishToMavenLocal)
}

// region publishing

val changelogFile = rootProject.file("CHANGELOG.md")

/** The section of CHANGELOG.md for [version], falling back to a placeholder when it is missing. */
fun changelogFor(version: String): String {
    if (!changelogFile.exists()) return "No changelog was specified."
    val lines = changelogFile.readLines()
    val start = lines.indexOfFirst { it.startsWith("## ") && it.contains(version) }
    if (start < 0) return "No changelog was specified."
    return lines.drop(start + 1)
        .takeWhile { !it.startsWith("## ") }
        .joinToString("\n")
        .trim()
        .ifEmpty { "No changelog was specified." }
}

val modrinthProjectId = "mo-chests"
val curseforgeProjectId = providers.gradleProperty("curseforgeProjectId").orNull

modrinth {
    token.set(providers.gradleProperty("modrinthToken"))
    projectId.set(modrinthProjectId)
    versionNumber.set(version.toString())
    versionName.set("$modName $version")
    versionType.set("release")
    uploadFile.set(tasks.jar)
    gameVersions.add(libs.versions.minecraft.get())
    loaders.add("neoforge")
    changelog.set(providers.provider { changelogFor(version.toString()) })
    dependencies {
        required.project("kotlin-for-forge")
        required.project("ldlib")
    }
}

// Minotaur reads the project at execution time, which Gradle 9's configuration cache forbids.
tasks.matching { it.name == "modrinth" || it.name == "modrinthSyncBody" }
    .configureEach { notCompatibleWithConfigurationCache("Minotaur reads Task.project at execution time") }

val publishCurseForge = tasks.register<net.darkhax.curseforgegradle.TaskPublishCurseForge>("publishCurseForge") {
    group = "publishing"
    description = "Uploads the built jar to CurseForge."
    apiToken = providers.gradleProperty("curseforgeApiToken").orNull
    debugMode = providers.gradleProperty("curseforgeDebug").orNull?.toBoolean() ?: false

    val file = upload(curseforgeProjectId ?: "0", tasks.jar)
    file.changelog = providers.provider { changelogFor(version.toString()) }.get()
    file.changelogType = "markdown"
    file.releaseType = "release"
    file.addGameVersion(libs.versions.minecraft.get())
    file.addModLoader("NeoForge")
    file.addEnvironment("Client", "Server")
    file.addRequirement("kotlin-for-forge", "ldlib")
}

tasks.register("publishMods") {
    group = "publishing"
    description = "Builds the jar and uploads it to Modrinth and CurseForge."
    if (curseforgeProjectId == null) {
        doFirst {
            throw GradleException("Set curseforgeProjectId in gradle.properties to publish to CurseForge.")
        }
    }
    dependsOn(tasks.build, tasks.modrinth, tasks.named("publishCurseForge"))
}

// endregion
