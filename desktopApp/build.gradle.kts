import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.compose.multiplatform)
}

kotlin { jvmToolchain(21) }

dependencies {
    implementation(project(":shared"))
    implementation(compose.desktop.currentOs)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.cio)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.zxing.core)
    implementation(libs.pdfbox)
    implementation(libs.fastexcel)
}

// Снимки экранов настоящего приложения в PNG (нужен запущенный сервер с демо-данными).
tasks.register<JavaExec>("screenshots") {
    group = "kapterka"
    description = "Рисует экраны приложения в PNG: desktopApp/build/screenshots"
    mainClass.set("ru.kapterka.desktop.dev.ScreenshotsKt")
    classpath = sourceSets["main"].runtimeClasspath
    args(layout.buildDirectory.dir("screenshots").get().asFile.absolutePath)
}

compose.desktop {
    application {
        mainClass = "ru.kapterka.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe)
            packageName = "Kapterka"
            packageVersion = "1.0.0"
            description = "Каптёрка — учёт инструмента и оборудования"
            vendor = "Каптёрка"
            windows {
                menuGroup = "Каптёрка"
                shortcut = true
                upgradeUuid = "6f3c2a7e-4b1d-4c8e-9a52-1f0d7b9e3c41"
            }
        }
    }
}
