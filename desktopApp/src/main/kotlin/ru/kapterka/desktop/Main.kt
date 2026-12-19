package ru.kapterka.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.delay
import ru.kapterka.desktop.screens.*
import ru.kapterka.desktop.theme.KColors
import ru.kapterka.desktop.theme.KShapes
import ru.kapterka.desktop.theme.KType
import ru.kapterka.desktop.ui.T
import ru.kapterka.shared.APP_NAME
import java.io.File

/**
 * Java на Windows создаёт служебный сокет-файл во временной папке; если в пути кириллица
 * (учётная запись «Никита»), сетевые функции не работают. Перенаправляем в путь без кириллицы.
 */
internal fun fixUnixDomainTmpDir() {
    if (System.getProperty("jdk.net.unixdomain.tmpdir") != null || !System.getProperty("os.name").startsWith("Windows")) return
    val tmp = System.getProperty("java.io.tmpdir")
    if (tmp.all { it.code < 128 } && !tmp.contains('~')) return
    val dir = File(System.getenv("PUBLIC") ?: "C:\\Users\\Public", "kapterka-tmp").apply { mkdirs() }
    System.setProperty("jdk.net.unixdomain.tmpdir", dir.absolutePath)
}

fun main() {
    fixUnixDomainTmpDir()
    val state = AppState()
    application {
        val window = rememberWindowState(size = DpSize(1440.dp, 900.dp), position = WindowPosition(Alignment.Center))
        Window(
            onCloseRequest = ::exitApplication,
            title = APP_NAME,
            state = window,
            icon = androidx.compose.ui.graphics.vector.rememberVectorPainter(Brand.appIcon),
            onPreviewKeyEvent = { state.onKey(it) },
        ) {
            this.window.minimumSize = java.awt.Dimension(1200, 760)
            App(state)
        }
    }
}

@Composable
fun App(state: AppState) {
    Box(
        Modifier.fillMaxSize().background(KColors.bgApp).pointerInput(Unit) {
            awaitPointerEventScope { while (true) { awaitPointerEvent(PointerEventPass.Initial); state.touch() } }
        },
    ) {
        when (state.screen) {
            Screen.Connect -> ConnectScreen(state)
            Screen.Login -> LoginScreen(state)
            Screen.Register -> RegisterScreen(state)
            Screen.Work -> Workplace(state)
            Screen.Terminal -> Terminal(state)
        }
        Toast(state)
    }
}

@Composable
private fun BoxScope.Toast(state: AppState) {
    val msg = state.toast ?: return
    LaunchedEffect(msg) { delay(3500); if (state.toast == msg) state.toast = null }
    Box(
        Modifier.align(Alignment.BottomCenter).padding(32.dp).widthIn(max = 640.dp).clip(KShapes.lg)
            .background(KColors.bgInverse).padding(horizontal = 24.dp, vertical = 16.dp),
    ) { T(msg, KType.smallStrong, KColors.textOnInverse) }
}
