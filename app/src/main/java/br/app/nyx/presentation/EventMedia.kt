package br.app.nyx.presentation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import br.app.nyx.domain.newId
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClockDialog(
    title: String,
    initial: LocalTime,
    date: LocalDate,
    suggested: Boolean,
    close: () -> Unit,
    confirm: (LocalTime) -> Boolean,
) {
    val clock = rememberTimePickerState(initial.hour, initial.minute, true)
    val screen = androidx.compose.ui.platform.LocalConfiguration.current
    var dial by rememberSaveable {
        mutableStateOf(screen.screenHeightDp >= 600 && screen.screenWidthDp >= 360)
    }
    var invalid by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(title) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    date.format(
                        java.time.format.DateTimeFormatter.ofPattern("EEEE, dd 'de' MMMM", pt)
                    ),
                    color = Muted,
                )
                if (suggested)
                    Text(
                        "Sugestão inicial: uma hora após o início.",
                        color = Muted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                if (dial) TimePicker(clock, layoutType = TimePickerLayoutType.Vertical)
                else TimeInput(clock)
                TextButton({ dial = !dial }) {
                    Text(if (dial) "Digitar horário" else "Usar relógio")
                }
                if (invalid)
                    Text(
                        "O fim deve ser posterior ao início. Para outro dia, selecione Dia final na agenda.",
                        color = Crimson,
                    )
            }
        },
        confirmButton = {
            Button({ invalid = !confirm(LocalTime.of(clock.hour, clock.minute)) }) {
                Text("Confirmar")
            }
        },
        dismissButton = {
            TextButton(close, Modifier.testTag("fechar-horario")) { Text("Cancelar") }
        },
    )
}

private fun documents(c: Context) = c.filesDir.resolve("documents").apply { mkdirs() }

internal fun importPhoto(c: Context, uri: Uri): String {
    val dir = documents(c)
    val temp = File.createTempFile("import-", ".part", dir)
    try {
        requireNotNull(c.contentResolver.openInputStream(uri)).use { input ->
            temp.outputStream().use { out -> input.copyTo(out) }
        }
        val probe = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(temp.path, probe)
        require(probe.outWidth > 0 && probe.outHeight > 0) {
            "O aparelho não conseguiu ler essa imagem."
        }
        val name = newId() + ".img"
        check(temp.renameTo(dir.resolve(name))) { "Não foi possível guardar a imagem." }
        return name
    } finally {
        temp.delete()
    }
}

@Composable
fun ImagePicker(busy: ((Boolean) -> Unit)? = null, added: (String) -> Unit) {
    val c = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val callback by rememberUpdatedState(added)
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            if (uris.isNotEmpty())
                scope.launch {
                    working = true
                    busy?.invoke(true)
                    error = ""
                    try {
                        for (uri in uris) callback(
                            withContext(Dispatchers.IO) { importPhoto(c, uri) }
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = e.localizedMessage ?: "Falha ao importar imagem."
                    } finally {
                        working = false
                        busy?.invoke(false)
                    }
                }
        }
    OutlinedButton({ launcher.launch(arrayOf("image/*")) }, enabled = !working) {
        Text(if (working) "Importando…" else "Adicionar imagens")
    }
    if (error.isNotEmpty()) Text(error, color = Crimson)
}

@Composable
private fun ImageContent(name: String, extent: Int, modifier: Modifier) {
    val c = LocalContext.current
    var readFinished by remember(name, extent) { mutableStateOf(false) }
    val bitmap by
        produceState<android.graphics.Bitmap?>(null, name, extent) {
            value =
                withContext(Dispatchers.IO) {
                    val file = documents(c).resolve(name)
                    runCatching {
                            if (Build.VERSION.SDK_INT >= 28)
                                ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) {
                                    decoder,
                                    info,
                                    _ ->
                                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                                    val size = info.size
                                    val ratio =
                                        minOf(
                                            1.0,
                                            extent.toDouble() / maxOf(size.width, size.height),
                                        )
                                    decoder.setTargetSize(
                                        maxOf(1, (size.width * ratio).toInt()),
                                        maxOf(1, (size.height * ratio).toInt()),
                                    )
                                }
                            else {
                                val probe =
                                    BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                BitmapFactory.decodeFile(file.path, probe)
                                var sample = 1
                                while (
                                    maxOf(probe.outWidth, probe.outHeight) / sample > extent
                                ) sample *= 2
                                val raw =
                                    BitmapFactory.decodeFile(
                                        file.path,
                                        BitmapFactory.Options().apply { inSampleSize = sample },
                                    ) ?: return@runCatching null
                                val orientation =
                                    runCatching {
                                            android.media
                                                .ExifInterface(file.path)
                                                .getAttributeInt("Orientation", 1)
                                        }
                                        .getOrDefault(1)
                                val transform =
                                    android.graphics.Matrix().apply {
                                        when (orientation) {
                                            2 -> setScale(-1f, 1f)
                                            3 -> setRotate(180f)
                                            4 -> setScale(1f, -1f)
                                            5 -> {
                                                setRotate(90f)
                                                postScale(-1f, 1f)
                                            }
                                            6 -> setRotate(90f)
                                            7 -> {
                                                setRotate(-90f)
                                                postScale(-1f, 1f)
                                            }
                                            8 -> setRotate(-90f)
                                        }
                                    }
                                if (transform.isIdentity) raw
                                else
                                    Bitmap.createBitmap(
                                            raw,
                                            0,
                                            0,
                                            raw.width,
                                            raw.height,
                                            transform,
                                            true,
                                        )
                                        .also { if (it !== raw) raw.recycle() }
                            }
                        }
                        .getOrNull()
                }
            readFinished = true
        }
    if (bitmap == null)
        Text(
            if (readFinished) "Não foi possível exibir esta imagem." else "Abrindo imagem…",
            color = Muted,
        )
    bitmap?.let {
        Image(
            it.asImageBitmap(),
            "Imagem do compromisso",
            modifier,
            contentScale = ContentScale.Fit,
        )
    }
}

@Composable
fun Photo(name: String) {
    var expanded by rememberSaveable(name) { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().clickable(onClickLabel = "Ampliar imagem") { expanded = true }) {
        ImageContent(name, 900, Modifier.fillMaxWidth().height(172.dp))
    }
    if (expanded)
        Dialog(
            { expanded = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(Modifier.fillMaxSize(), color = CanvasNight) {
                Column(Modifier.systemBarsPadding().padding(16.dp)) {
                    var zoom by remember { mutableFloatStateOf(1f) }
                    var offset by remember { mutableStateOf(Offset.Zero) }
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                        val width = constraints.maxWidth.toFloat()
                        val height = constraints.maxHeight.toFloat()
                        val gestures = rememberTransformableState { factor, pan, _ ->
                            zoom = (zoom * factor).coerceIn(1f, 5f)
                            val x = (zoom - 1) * width / 2
                            val y = (zoom - 1) * height / 2
                            offset =
                                Offset(
                                    (offset.x + pan.x).coerceIn(-x, x),
                                    (offset.y + pan.y).coerceIn(-y, y),
                                )
                        }
                        ImageContent(
                            name,
                            3200,
                            Modifier.fillMaxSize().transformable(gestures).graphicsLayer {
                                scaleX = zoom
                                scaleY = zoom
                                translationX = offset.x
                                translationY = offset.y
                            },
                        )
                    }
                    Button({ expanded = false }, Modifier.fillMaxWidth()) { Text("Fechar imagem") }
                }
            }
        }
}
