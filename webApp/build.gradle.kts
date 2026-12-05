import java.security.MessageDigest
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    js {
        browser()
        binaries.executable()
    }

    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        browser()
        binaries.executable()
    }

    sourceSets {
        commonMain.dependencies {
            implementation(project(":shared"))

            implementation(libs.compose.ui)
        }
    }
}

tasks.named("wasmJsBrowserDistribution") {
    doLast {
        val root = (this as Sync).destinationDir
        val assets = root.walkTopDown().onEnter { directory -> directory == root || !directory.name.startsWith(".") }.filter { file ->
            file.isFile && !file.name.startsWith(".") && !file.name.endsWith(".map") && file.name != "offline-assets.js"
        }.sortedBy { it.relativeTo(root).invariantSeparatorsPath }.toList()
        val digest = MessageDigest.getInstance("SHA-256")
        for (file in assets) {
            digest.update(file.relativeTo(root).invariantSeparatorsPath.encodeToByteArray())
            digest.update(file.readBytes())
        }
        val version = digest.digest().joinToString("") { "%02x".format(it) }
        val urls = assets.joinToString(",") {
            val name = it.relativeTo(root).invariantSeparatorsPath
            "\"./${name.replace("\\", "\\\\").replace("\"", "\\\"")}\""
        }
        root.resolve("offline-assets.js").writeText(
            "self.OFFLINE_VERSION = \"$version\";\nself.OFFLINE_ASSETS = [$urls];\n"
        )
    }
}
