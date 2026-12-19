package ru.kapterka.android

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import ru.kapterka.android.ui.KColors
import ru.kapterka.android.ui.KType
import ru.kapterka.android.ui.T
import java.util.concurrent.Executors

/**
 * Камера-сканер: CameraX показывает изображение, ML Kit (встроенная модель, работает без интернета)
 * распознаёт QR-коды. Один и тот же код не срабатывает дважды подряд в течение 2 секунд.
 */
@Composable
fun CameraScanner(modifier: Modifier = Modifier, onCode: (String) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) ask.launch(Manifest.permission.CAMERA) }
    val latest by rememberUpdatedState(onCode)

    Box(modifier.background(KColors.bgInverse), contentAlignment = Alignment.Center) {
        if (granted) {
            AndroidView(factory = { ctx ->
                val view = PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
                val providerFuture = ProcessCameraProvider.getInstance(ctx)
                providerFuture.addListener({
                    val provider = providerFuture.get()
                    val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
                    val scanner = BarcodeScanning.getClient(BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build())
                    var last = ""; var lastAt = 0L
                    val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                    analysis.setAnalyzer(Executors.newSingleThreadExecutor()) { proxy ->
                        val img = proxy.image
                        if (img == null) { proxy.close(); return@setAnalyzer }
                        scanner.process(InputImage.fromMediaImage(img, proxy.imageInfo.rotationDegrees))
                            .addOnSuccessListener { codes ->
                                val v = codes.firstOrNull()?.rawValue
                                val now = System.currentTimeMillis()
                                if (v != null && (v != last || now - lastAt > 2000)) { last = v; lastAt = now; ContextCompat.getMainExecutor(ctx).execute { latest(v) } }
                            }
                            .addOnCompleteListener { proxy.close() }
                    }
                    runCatching { provider.unbindAll(); provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis) }
                }, ContextCompat.getMainExecutor(ctx))
                view
            }, modifier = Modifier.fillMaxSize())
        } else {
            T("Разрешите доступ к камере, чтобы сканировать QR-коды. Номер можно ввести вручную.", KType.body, KColors.textOnInverse, Modifier.padding(32.dp))
        }
        // Затемнение сверху и снизу: белые подписи и кнопка «закрыть» читаются на любом кадре.
        val shade = Color.Black.copy(alpha = 0.55f)
        Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(160.dp).background(Brush.verticalGradient(listOf(shade, Color.Transparent))))
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(160.dp).background(Brush.verticalGradient(listOf(Color.Transparent, shade))))
        // Рамка-видоискатель
        Canvas(Modifier.size(240.dp)) {
            val s = size.width; val l = s * 0.22f; val w = 6.dp.toPx(); val c = KColors.bgBrand
            listOf(Offset(0f, 0f) to Pair(1, 1), Offset(s, 0f) to Pair(-1, 1), Offset(0f, s) to Pair(1, -1), Offset(s, s) to Pair(-1, -1)).forEach { (o, d) ->
                drawLine(c, o, Offset(o.x + d.first * l, o.y), w, StrokeCap.Round)
                drawLine(c, o, Offset(o.x, o.y + d.second * l), w, StrokeCap.Round)
            }
        }
    }
}
