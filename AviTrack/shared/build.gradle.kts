import groovy.json.JsonSlurper
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Base64
import java.util.Properties

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinSerialization)
}

abstract class GenerateSupabaseConfig : DefaultTask() {
    @get:Input
    abstract val demoUrl: Property<String>

    @get:Input
    abstract val demoAnonKey: Property<String>

    @get:Input
    @get:Optional
    abstract val overrideUrl: Property<String>

    @get:Input
    @get:Optional
    abstract val overrideAnonKey: Property<String>

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun generate() {
        val customUrl = overrideUrl.orNull?.trim()
        val customKey = overrideAnonKey.orNull?.trim()
        val useDemo = customUrl == null && customKey == null
        val url = if (useDemo) demoUrl.get().trim() else customUrl.orEmpty()
        val key = if (useDemo) demoAnonKey.get().trim() else customKey.orEmpty()
        require(url.isNotEmpty() && key.isNotEmpty()) {
            "Set both SUPABASE_URL and SUPABASE_ANON_KEY when overriding the demo credentials."
        }
        require(key.startsWith("sb_publishable_") || isLegacyAnonKey(key)) {
            "SUPABASE_ANON_KEY must be a Supabase publishable key or legacy anon JWT."
        }
        val output = outputDirectory.file("SupabaseBuildConfig.kt").get().asFile
        output.parentFile.mkdirs()
        output.writeText(
            """
            package org.avitrack.app.data.remote

            internal object SupabaseBuildConfig {
                const val url: String = ${kotlinString(url)}
                const val anonKey: String = ${kotlinString(key)}
            }
            """.trimIndent() + "\n",
        )
    }

    private fun isLegacyAnonKey(key: String): Boolean = runCatching {
        val parts = key.split('.')
        if (parts.size != 3 || !key.startsWith("eyJ")) return false
        val payload = Base64.getUrlDecoder().decode(parts[1]).decodeToString()
        (JsonSlurper().parseText(payload) as? Map<*, *>)?.get("role") == "anon"
    }.getOrDefault(false)

    private fun kotlinString(value: String): String =
        "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\\$")
            .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t") + "\""
}

val localProperties = providers.fileContents(rootProject.layout.projectDirectory.file("local.properties"))
    .asText.map { contents -> Properties().apply { load(contents.reader()) } }

val demoProperties = providers.fileContents(rootProject.layout.projectDirectory.file("gradle/supabase-demo.properties"))
    .asText.map { contents -> Properties().apply { load(contents.reader()) } }

fun supabaseSetting(name: String): Provider<String> = providers.gradleProperty(name)
    .orElse(providers.environmentVariable(name))
    .orElse(localProperties.map { it.getProperty(name) })

val generateSupabaseConfig = tasks.register<GenerateSupabaseConfig>("generateSupabaseConfig") {
    demoUrl.set(demoProperties.map { it.getProperty("SUPABASE_URL") })
    demoAnonKey.set(demoProperties.map { it.getProperty("SUPABASE_ANON_KEY") })
    overrideUrl.set(supabaseSetting("SUPABASE_URL"))
    overrideAnonKey.set(supabaseSetting("SUPABASE_ANON_KEY"))
    outputDirectory.set(layout.buildDirectory.dir("generated/supabase/commonMain"))
}

kotlin {
    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    listOf(
        iosArm64(),
        iosSimulatorArm64()
    ).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "Shared"
            isStatic = true
        }
    }
    jvm()
    js {
        browser()
        binaries.executable()
    }
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        browser()
        binaries.executable()
    }
    android {
        namespace = "org.avitrack.app.shared"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()
        compilerOptions {
            jvmTarget = JvmTarget.JVM_11
        }
        androidResources {
            enable = true
        }
        withHostTest {
            isIncludeAndroidResources = true
        }
        withDeviceTestBuilder {
            sourceSetTreeName = "test"
        }.configure {
            instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        }
    }
    sourceSets {
        commonMain {
            kotlin.srcDir(generateSupabaseConfig)
        }
        androidMain.dependencies {
            implementation(libs.ktor.client.okhttp)
            implementation(libs.androidx.activity.compose)
            implementation(libs.compose.uiToolingPreview)
            implementation(libs.compose.uiTooling)
        }
        commonMain.dependencies {
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.contentNegotiation)
            implementation(libs.ktor.serialization.kotlinxJson)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3)
            implementation(libs.compose.ui)
            implementation(libs.compose.components.resources)
            implementation(libs.compose.uiToolingPreview)
            implementation(libs.androidx.lifecycle.viewmodelCompose)
            implementation(libs.androidx.lifecycle.runtimeCompose)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
        jsMain.dependencies {
            implementation(libs.wrappers.browser)
            implementation(libs.ktor.client.js)
        }
        wasmJsMain.dependencies {
            implementation(libs.ktor.client.js)
        }
        jvmMain.dependencies {
            implementation(libs.ktor.client.cio)
        }
        iosMain.dependencies {
            implementation(libs.ktor.client.darwin)
        }
        getByName("androidDeviceTest").dependencies {
            implementation(libs.androidx.testRunner)
        }
    }
}

dependencies {
    androidRuntimeClasspath(libs.compose.uiTooling)
}
