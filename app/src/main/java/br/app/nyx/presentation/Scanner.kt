package br.app.nyx.presentation

import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import br.app.nyx.core.allowed
import br.app.nyx.domain.*
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognizer
import java.time.LocalDateTime
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

private val analysisExecutor = Executors.newSingleThreadExecutor()

data class Scan(val content: String, val file: String, val kind: Kind)

private fun storeFrame(c: Context, frame: ImageProxy): String {
    val src = frame.toBitmap()
    val rotation =
        android.graphics.Matrix().apply { postRotate(frame.imageInfo.rotationDegrees.toFloat()) }
    val bitmap = Bitmap.createBitmap(src, 0, 0, src.width, src.height, rotation, true)
    val file = c.filesDir.resolve("documents").apply { mkdirs() }.resolve(newId() + ".jpg")
    try {
        file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it)) }
    } finally {
        if (src !== bitmap) src.recycle()
        bitmap.recycle()
    }
    return file.name
}

@androidx.annotation.OptIn(ExperimentalGetImage::class)
@Composable
private fun LiveCamera(
    kind: Kind,
    barcode: BarcodeScanner,
    ocr: TextRecognizer,
    onScan: (Scan) -> Unit,
    onError: (String) -> Unit,
) {
    val c = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(c).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE }
    }
    val main = remember { ContextCompat.getMainExecutor(c) }
    val deliver by rememberUpdatedState(onScan)
    val report by rememberUpdatedState(onError)
    Box(Modifier.fillMaxWidth().height(280.dp), contentAlignment = Alignment.Center) {
        AndroidView({ previewView }, Modifier.fillMaxSize())
        Box(
            Modifier.fillMaxWidth(.84f)
                .height(if (kind == Kind.BARCODE) 96.dp else 200.dp)
                .border(2.dp, Green, RoundedCornerShape(12.dp))
        )
    }
    DisposableEffect(owner, kind) {
        val executor = analysisExecutor
        val closed = AtomicBoolean(false)
        val done = AtomicBoolean(false)
        val provider = ProcessCameraProvider.getInstance(c)
        val preview =
            Preview.Builder().build().apply { setSurfaceProvider(previewView.surfaceProvider) }
        val analysis =
            ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
        analysis.setAnalyzer(executor) { frame ->
            val media = frame.image
            if (closed.get() || done.get() || media == null) {
                frame.close()
                return@setAnalyzer
            }
            fun result(text: String) {
                if (text.isBlank() || closed.get() || !done.compareAndSet(false, true)) return
                runCatching { Scan(text, storeFrame(c, frame), kind) }
                    .onSuccess { scan -> main.execute { if (!closed.get()) deliver(scan) } }
                    .onFailure {
                        done.set(false)
                        main.execute {
                            if (!closed.get()) report("Não foi possível salvar a imagem.")
                        }
                    }
            }
            try {
                val image = InputImage.fromMediaImage(media, frame.imageInfo.rotationDegrees)
                val task =
                    if (kind == Kind.BARCODE)
                        barcode.process(image).addOnSuccessListener(executor) { codes ->
                            codes
                                .firstNotNullOfOrNull { it.rawValue }
                                ?.let { result(Boleto.line(it)) }
                        }
                    else ocr.process(image).addOnSuccessListener(executor) { result(it.text) }
                task
                    .addOnFailureListener(main) {
                        if (!closed.get()) report("Leitura indisponível. Reabra a câmera.")
                    }
                    .addOnCompleteListener(executor) { frame.close() }
            } catch (e: Exception) {
                frame.close()
                main.execute { if (!closed.get()) report("Não foi possível analisar a imagem.") }
            }
        }
        provider.addListener(
            {
                if (!closed.get())
                    runCatching {
                            provider
                                .get()
                                .bindToLifecycle(
                                    owner,
                                    CameraSelector.DEFAULT_BACK_CAMERA,
                                    preview,
                                    analysis,
                                )
                        }
                        .onFailure {
                            report("Câmera traseira indisponível. O histórico continua acessível.")
                        }
            },
            main,
        )
        onDispose {
            closed.set(true)
            analysis.clearAnalyzer()
            if (provider.isDone) runCatching { provider.get().unbind(preview, analysis) }
        }
    }
}

@Composable
fun ScannerPage(
    state: ScreenState,
    revealed: Boolean,
    barcode: BarcodeScanner,
    ocr: TextRecognizer,
    dispatch: (Action) -> Unit,
) {
    val c = LocalContext.current
    val clip = LocalClipboardManager.current
    var active by remember { mutableStateOf(false) }
    var permissionHint by remember { mutableStateOf("") }
    val request =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            active = it
            permissionHint =
                if (it) ""
                else
                    "Para ler um documento, permita a câmera em Ajustes. O histórico continua disponível."
        }
    var draft by remember { mutableStateOf<Event?>(null) }
    var mode by remember { mutableStateOf(Kind.BARCODE) }
    var scan by remember { mutableStateOf<Scan?>(null) }
    var error by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var target by remember { mutableStateOf<String?>(null) }
    val rows = state.entries.filter { !it.event.isPrivate || revealed }
    val found = scan
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Heading("Cereon Agenda", "Scanner")
        Choices(listOf("Boleto", "Texto de um documento"), if (mode == Kind.BARCODE) 0 else 1) {
            mode = if (it == 0) Kind.BARCODE else Kind.OCR_TEXT
            scan = null
            error = ""
        }
        if (found == null && !active)
            Panel {
                Text(
                    if (mode == Kind.BARCODE) "Guarde um boleto na agenda"
                    else "Transforme uma foto em texto",
                    style = MaterialTheme.typography.titleLarge,
                    color = Ink,
                )
                Text(
                    if (mode == Kind.BARCODE)
                        "Aponte para as barras do boleto. Você poderá copiar a linha digitável e anexar a imagem ao compromisso de pagamento."
                    else
                        "Enquadre uma receita ou um comprovante. Revise o texto reconhecido, copie o que precisar e guarde a foto no compromisso.",
                    color = Muted,
                )
                Button({
                    error = ""
                    permissionHint = ""
                    if (c.allowed(Manifest.permission.CAMERA)) active = true
                    else request.launch(Manifest.permission.CAMERA)
                }) {
                    Text(
                        if (mode == Kind.BARCODE) "Ler código com a câmera"
                        else "Ler texto com a câmera"
                    )
                }
                if (permissionHint.isNotEmpty()) Text(permissionHint, color = Amber)
            }
        else if (found == null && error.isEmpty()) {
            LiveCamera(
                mode,
                barcode,
                ocr,
                {
                    active = false
                    scan = it
                    title =
                        if (it.kind == Kind.BARCODE) "Boleto escaneado"
                        else it.content.lineSequence().first().take(70)
                },
                { error = it },
            )
            Text(
                if (mode == Kind.BARCODE) "Enquadre o código de barras na guia."
                else "Enquadre o texto e mantenha a câmera firme.",
                color = Muted,
            )
        }
        if (active && found == null)
            TextButton({
                active = false
                error = ""
            }) {
                Text("Fechar câmera")
            }
        if (error.isNotEmpty()) {
            Text(error, color = Amber)
            TextButton({ error = "" }) { Text("Tentar novamente") }
        }
        if (found != null)
            Panel {
                Text("Revisar leitura", style = MaterialTheme.typography.titleMedium)
                Text(found.content)
                TextButton({ clip.setText(AnnotatedString(found.content)) }) { Text("Copiar") }
                val options =
                    listOf("Novo compromisso") +
                        rows.map { it.event.title + " · " + it.event.startDateTime.format(stamp) }
                var menu by remember { mutableStateOf(false) }
                val index = rows.indexOfFirst { it.event.id == target } + 1
                Box {
                    OutlinedButton({ menu = true }) { Text(options[index]) }
                    DropdownMenu(menu, { menu = false }, Modifier.heightIn(max = 280.dp)) {
                        options.forEachIndexed { i, s ->
                            DropdownMenuItem(
                                { Text(s) },
                                {
                                    target = rows.getOrNull(i - 1)?.event?.id
                                    menu = false
                                },
                            )
                        }
                    }
                }
                if (index == 0) Field("Título do compromisso", title) { title = it }
                Button(
                    {
                        val e = rows.find { it.event.id == target }?.event
                        val now = LocalDateTime.now().plusMinutes(5)
                        val item =
                            e
                                ?: Event(
                                    title = title.trim(),
                                    description = found.content,
                                    categoryId = state.categories.first().id,
                                    startDateTime = now,
                                    endDateTime = null,
                                )
                        if (e == null) draft = item
                        else {
                            dispatch(
                                Action.Attach(
                                    Attachment(
                                        eventId = e.id,
                                        type = found.kind,
                                        extractedContent = found.content,
                                        localFileUri = found.file,
                                    )
                                )
                            )
                            scan = null
                            target = null
                            active = false
                        }
                    },
                    enabled = state.categories.isNotEmpty() && (index > 0 || title.isNotBlank()),
                ) {
                    Text(if (index == 0) "Escolher data e horário" else "Anexar a este compromisso")
                }
                TextButton({
                    scan = null
                    active = true
                }) {
                    Text("Refazer leitura")
                }
            }
        Text("Histórico", style = MaterialTheme.typography.titleLarge)
        if (rows.none { entry -> entry.attachments.any { it.type != Kind.IMAGE_PATH } })
            Text("Os documentos salvos aparecem aqui.", color = Muted)
        rows.reversed().forEach { entry ->
            entry.attachments
                .filter { it.type != Kind.IMAGE_PATH }
                .forEach { a ->
                    Panel {
                        Text(entry.event.title)
                        Text(a.extractedContent, maxLines = 3, color = Muted)
                        TextButton({ clip.setText(AnnotatedString(a.extractedContent)) }) {
                            Text("Copiar")
                        }
                    }
                }
        }
    }
    val pending = draft
    if (pending != null && found != null)
        Editor(
            state.categories,
            remember(state.entries) { state.entries.map { it.event } },
            pending.startDateTime.toLocalDate(),
            pending,
            { draft = null },
            newDraft = true,
            linkedImages = listOf(found.file),
        ) { event, photos ->
            dispatch(
                Action.Save(
                    event,
                    Attachment(
                        eventId = event.id,
                        type = found.kind,
                        extractedContent = found.content,
                        localFileUri = found.file,
                    ),
                    photos,
                )
            )
            draft = null
            scan = null
            target = null
            active = false
        }
}
