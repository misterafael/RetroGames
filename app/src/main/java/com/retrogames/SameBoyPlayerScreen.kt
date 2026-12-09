package com.retrogames

import android.content.Context
import android.graphics.Bitmap
import android.hardware.input.InputManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.snapshotFlow

private val playerBackground = Color(0xFF10131C)
private val playerAccent = Color(0xFF72E0B5)
private val sameBoySaveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/**
 * Player interno inicial para Game Boy / Game Boy Color.
 * O arquivo é lido pelo ContentResolver (SAF), sem caminhos arbitrários.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SameBoyPlayerScreen(
    gameUri: android.net.Uri,
    gameName: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val core = remember { SameBoyNative() }
    val lock = remember { Any() }
    var sessionAcquired by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var frameBitmap by remember { mutableStateOf<Bitmap?>(null) }
    val framePixels = remember { IntArray(160 * 144) }
    var frameVersion by remember { mutableStateOf(0) }
    var romBytesForSave by remember { mutableStateOf<ByteArray?>(null) }
    var showSavePrompt by remember { mutableStateOf(false) }
    var saveDecision by remember { mutableStateOf<Boolean?>(null) }
    val latestReady by rememberUpdatedState(ready)
    val latestRomBytes by rememberUpdatedState(romBytesForSave)
    val lifecycleOwner = LocalLifecycleOwner.current
    var isForeground by remember { mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    val inputManager = remember(context) {
        context.getSystemService(Context.INPUT_SERVICE) as InputManager
    }
    fun connectedGamepad(): Boolean = InputDevice.getDeviceIds().any { id ->
        val device = InputDevice.getDevice(id)
        device != null && !device.isVirtual &&
            ((device.sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
             (device.sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK)
    }
    var hasPhysicalController by remember { mutableStateOf(connectedGamepad()) }
    var analogButtons by remember { mutableStateOf(setOf<Int>()) }

    DisposableEffect(inputManager) {
        val listener = object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(deviceId: Int) {
                hasPhysicalController = connectedGamepad()
            }
            override fun onInputDeviceRemoved(deviceId: Int) {
                hasPhysicalController = connectedGamepad()
                analogButtons.forEach { button ->
                    synchronized(lock) { if (ready) core.nativeSetButton(button, false) }
                }
                analogButtons = emptySet()
            }
            override fun onInputDeviceChanged(deviceId: Int) {
                hasPhysicalController = connectedGamepad()
            }
        }
        inputManager.registerInputDeviceListener(listener, null)
        hasPhysicalController = connectedGamepad()
        onDispose { inputManager.unregisterInputDeviceListener(listener) }
    }

    DisposableEffect(core, lifecycleOwner) {
        val ownsSession = NativePlayerSessionCoordinator.acquire("sameboy", core)
        sessionAcquired = ownsSession
        if (!ownsSession) {
            loading = false
            error = "Já existe uma sessão Game Boy ativa. Feche a partida atual antes de abrir outra."
        }
        fun saveBattery() {
            val rom = latestRomBytes ?: return
            val bytes = synchronized(lock) { if (latestReady) core.nativeGetBatterySave() else null }
            if (bytes != null && bytes.isNotEmpty()) {
                sameBoySaveScope.launch {
                    RetroGamesStorage.writeSameBoySave(context.applicationContext, gameName, rom, bytes)
                }
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isForeground = true
                Lifecycle.Event.ON_PAUSE -> {
                    isForeground = false
                    saveBattery()
                }
                else -> Unit
            }
        }
        lifecycleOwner?.lifecycle?.addObserver(observer)
        onDispose {
            lifecycleOwner?.lifecycle?.removeObserver(observer)
            saveBattery()
            if (ownsSession) {
                synchronized(lock) { core.nativeClose() }
                NativePlayerSessionCoordinator.release("sameboy", core)
            }
        }
    }


    if (showSavePrompt) {
        AlertDialog(
            onDismissRequest = { saveDecision = false },
            title = { Text("Partida salva encontrada") },
            text = { Text("Este jogo já tem dados salvos. Deseja continuar de onde parou ou começar uma nova partida? A partida anterior será guardada em um backup.") },
            confirmButton = {
                TextButton(onClick = { saveDecision = true }) { Text("Continuar") }
            },
            dismissButton = {
                TextButton(onClick = { saveDecision = false }) { Text("Novo jogo") }
            }
        )
    }

    LaunchedEffect(gameUri, sessionAcquired) {
        if (!sessionAcquired) return@LaunchedEffect
        loading = true
        error = null
        val romResult = withContext(Dispatchers.IO) {
            runCatching {
                val maxRomBytes = 8L * 1024L * 1024L
                context.contentResolver.openInputStream(gameUri)?.use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > maxRomBytes) {
                            throw IllegalArgumentException("Arquivo muito grande para Game Boy / Game Boy Color (limite de 8 MB).")
                        }
                        output.write(buffer, 0, count)
                    }
                    val bytes = output.toByteArray()
                    if (bytes.size < 0x150) {
                        throw IllegalArgumentException("Arquivo pequeno demais para ser uma ROM válida de Game Boy.")
                    }
                    bytes
                } ?: error("Não foi possível ler o jogo selecionado.")
            }
        }
        val rom = romResult.getOrElse {
            loading = false
            error = it.message ?: "Não foi possível ler o jogo selecionado."
            return@LaunchedEffect
        }
        romBytesForSave = rom
        val existingSave = withContext(Dispatchers.IO) {
            RetroGamesStorage.readSameBoySave(context.applicationContext, gameName, rom)
        }
        val shouldContinue = if (existingSave != null) {
            showSavePrompt = true
            val choice = snapshotFlow { saveDecision }.first { it != null } == true
            showSavePrompt = false
            if (!choice) {
                // Preserve the previous progress before starting a fresh session.
                withContext(Dispatchers.IO) { RetroGamesStorage.createSavesBackup(context.applicationContext) }
            }
            choice
        } else false
        val loaded = withContext(Dispatchers.Default) {
            synchronized(lock) {
                val gameLoaded = core.nativeLoadGame(rom)
                if (gameLoaded && shouldContinue) core.nativeLoadBatterySave(existingSave!!)
                gameLoaded
            }
        }
        if (loaded) frameBitmap = Bitmap.createBitmap(160, 144, Bitmap.Config.ARGB_8888)
        ready = loaded
        loading = false
        if (!loaded) error = "O núcleo não conseguiu carregar este arquivo. Verifique se a ROM é GB ou GBC válida."
    }

    LaunchedEffect(ready, isForeground) {
        if (ready && isForeground) {
            val sampleRate = 44100
            val minBuffer = AudioTrack.getMinBufferSize(
                sampleRate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4096)
            val track = AudioTrack(
                AudioManager.STREAM_MUSIC,
                sampleRate,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuffer,
                AudioTrack.MODE_STREAM
            )
            try {
                track.play()
                while (true) {
                    val audio = synchronized(lock) { core.nativeReadAudio(2048) }
                    if (audio != null && audio.isNotEmpty()) {
                        track.write(audio, 0, audio.size, AudioTrack.WRITE_BLOCKING)
                    } else {
                        delay(4)
                    }
                }
            } finally {
                runCatching { track.pause() }
                runCatching { track.flush() }
                track.release()
            }
        }
    }

    LaunchedEffect(ready, isForeground) {
        if (ready && isForeground) {
            while (true) {
                val copied = withContext(Dispatchers.Default) {
                    synchronized(lock) {
                        core.nativeRunFrame()
                        core.nativeCopyFrame(framePixels)
                    }
                }
                if (copied) {
                    frameBitmap?.setPixels(framePixels, 0, 160, 0, 0, 160, 144)
                    frameVersion++
                }
                delay(16)
            }
        }
    }

    // O perfil padrão é criado uma única vez; alterações do usuário ficam salvas no aparelho.
    val mappingPrefs = remember(context) {
        context.getSharedPreferences("retrogames_controller", Context.MODE_PRIVATE)
    }
    fun defaultControllerMapping(): Map<Int, Int> = mapOf(
        KeyEvent.KEYCODE_DPAD_RIGHT to 0,
        KeyEvent.KEYCODE_DPAD_LEFT to 1,
        KeyEvent.KEYCODE_DPAD_UP to 2,
        KeyEvent.KEYCODE_DPAD_DOWN to 3,
        KeyEvent.KEYCODE_BUTTON_A to 4,
        KeyEvent.KEYCODE_BUTTON_X to 4,
        KeyEvent.KEYCODE_Z to 4,
        KeyEvent.KEYCODE_BUTTON_B to 5,
        KeyEvent.KEYCODE_BUTTON_Y to 5,
        KeyEvent.KEYCODE_X to 5,
        KeyEvent.KEYCODE_BUTTON_SELECT to 6,
        KeyEvent.KEYCODE_SHIFT_LEFT to 6,
        KeyEvent.KEYCODE_BUTTON_THUMBL to 6,
        KeyEvent.KEYCODE_BUTTON_START to 7,
        KeyEvent.KEYCODE_ENTER to 7,
        KeyEvent.KEYCODE_BUTTON_THUMBR to 7,
        KeyEvent.KEYCODE_BUTTON_L1 to 6,
        KeyEvent.KEYCODE_BUTTON_R1 to 7
    )
    fun readControllerMapping(): Map<Int, Int> {
        val defaults = defaultControllerMapping()
        val saved = mappingPrefs.getString("mapping_v1", null) ?: return defaults
        val custom = saved.split(",").mapNotNull { item ->
            val parts = item.split(":")
            if (parts.size != 2) null else runCatching {
                parts[0].toInt() to parts[1].toInt()
            }.getOrNull()
        }.toMap()
        return if (custom.isEmpty()) defaults else custom
    }
    var controllerMapping by remember { mutableStateOf(readControllerMapping()) }
    var mappingCaptureFor by remember { mutableStateOf<Int?>(null) }
    var showControllerSettings by remember { mutableStateOf(false) }
    fun saveControllerMapping(updated: Map<Int, Int>) {
        controllerMapping = updated
        mappingPrefs.edit().putString(
            "mapping_v1",
            updated.entries.joinToString(",") { "${it.key}:${it.value}" }
        ).apply()
    }
    fun keyForAndroid(code: Int): Int? = controllerMapping[code]

    Surface(
        Modifier.fillMaxSize()
            .pointerInteropFilter { motion ->
                val isController =
                    (motion.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK ||
                    (motion.source and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                if (!isController) {
                    false
                } else {
                    if (motion.action == MotionEvent.ACTION_MOVE) {
                        val mapped = SameBoyControllerMapper.mapAxes(
                            ControllerAxisState(
                                x = motion.getAxisValue(MotionEvent.AXIS_X),
                                y = motion.getAxisValue(MotionEvent.AXIS_Y),
                                hatX = motion.getAxisValue(MotionEvent.AXIS_HAT_X),
                                hatY = motion.getAxisValue(MotionEvent.AXIS_HAT_Y)
                            )
                        )
                        val previous = analogButtons
                        (previous - mapped).forEach { button ->
                            synchronized(lock) { if (ready) core.nativeSetButton(button, false) }
                        }
                        (mapped - previous).forEach { button ->
                            synchronized(lock) { if (ready) core.nativeSetButton(button, true) }
                        }
                        analogButtons = mapped
                    }
                    true
                }
            }
            .onPreviewKeyEvent { event ->
                val code = event.key.keyCode.toInt()
                val captureTarget = mappingCaptureFor
                if (captureTarget != null && event.type == KeyEventType.KeyDown) {
                    val updated = controllerMapping.filterValues { it != captureTarget } + (code to captureTarget)
                    saveControllerMapping(updated)
                    mappingCaptureFor = null
                    showControllerSettings = true
                    true
                } else {
                    val button = keyForAndroid(code)
                    if (button == null) false else {
                        synchronized(lock) {
                            core.nativeSetButton(button, event.type == KeyEventType.KeyDown)
                        }
                        true
                    }
                }
            }
            .focusable(),
        color = playerBackground
    ) {
        Column(
            Modifier.fillMaxSize().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack) { Text("← Biblioteca", color = playerAccent) }
                Spacer(Modifier.weight(1f))
                Text("GAME BOY / COLOR", color = playerAccent, fontSize = 12.sp)
            }
            Text(gameName, color = Color.White, fontSize = 16.sp, maxLines = 1)
            if (ready && hasPhysicalController) {
                TextButton(onClick = { showControllerSettings = true }) {
                    Text("Configurar controle", color = playerAccent)
                }
            }
            if (showControllerSettings) {
                AlertDialog(
                    onDismissRequest = {
                        showControllerSettings = false
                        mappingCaptureFor = null
                    },
                    title = { Text(if (mappingCaptureFor == null) "Mapeamento do controle" else "Pressione o botão desejado") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf("Direita" to 0, "Esquerda" to 1, "Cima" to 2, "Baixo" to 3,
                                "A" to 4, "B" to 5, "Select" to 6, "Start" to 7).forEach { (label, target) ->
                                TextButton(
                                    onClick = { mappingCaptureFor = target; showControllerSettings = false }
                                ) { Text("Definir $label", color = playerAccent) }
                            }
                            TextButton(onClick = {
                                saveControllerMapping(defaultControllerMapping())
                                mappingCaptureFor = null
                            }) { Text("Restaurar padrão", color = Color(0xFFFFC857)) }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            showControllerSettings = false
                            mappingCaptureFor = null
                        }) { Text("Fechar") }
                    }
                )
            }
            if (mappingCaptureFor != null) {
                AlertDialog(
                    onDismissRequest = { mappingCaptureFor = null },
                    title = { Text("Aguardando botão do controle") },
                    text = { Text("Pressione no controle físico a tecla que deseja associar. A alteração será salva neste aparelho.") },
                    confirmButton = {
                        TextButton(onClick = { mappingCaptureFor = null }) { Text("Cancelar") }
                    }
                )
            }
            Box(
                Modifier.fillMaxWidth().weight(1f)
                    .background(Color(0xFF202A2A), androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                    .padding(12.dp),
                contentAlignment = Alignment.Center
            ) {
                when {
                    loading -> CircularProgressIndicator(color = playerAccent)
                    error != null -> Text(error!!, color = Color(0xFFFFC857))
                    frameBitmap != null -> key(frameVersion) {
                        Image(
                            bitmap = frameBitmap!!.asImageBitmap(),
                            contentDescription = "Tela do jogo $gameName",
                            modifier = Modifier.fillMaxWidth().aspectRatio(160f / 144f)
                        )
                    }
                    else -> Text("Preparando jogo...", color = Color.White)
                }
            }
            if (ready && !hasPhysicalController) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        PlayerKey("▲", 2, core, lock)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PlayerKey("◀", 1, core, lock)
                            PlayerKey("▼", 3, core, lock)
                            PlayerKey("▶", 0, core, lock)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        PlayerKey("SELECT", 6, core, lock, wide = true)
                        PlayerKey("START", 7, core, lock, wide = true)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PlayerKey("B", 5, core, lock, round = true)
                        PlayerKey("A", 4, core, lock, round = true)
                    }
                }
            }
            if (ready) {
                Text(
                    if (hasPhysicalController) "Controle físico conectado — controles virtuais ocultos"
                    else "Controles virtuais ativos • conecte um controle para ocultá-los",
                    color = Color(0xFFADB7CB), fontSize = 11.sp
                )
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun PlayerKey(
    label: String,
    key: Int,
    core: SameBoyNative,
    lock: Any,
    wide: Boolean = false,
    round: Boolean = false
) {
    Box(
        Modifier
            .then(if (wide) Modifier.width(76.dp) else Modifier.size(if (round) 54.dp else 48.dp))
            .height(if (wide) 38.dp else if (round) 54.dp else 48.dp)
            .background(if (round) Color(0xFF4B2944) else Color(0xFF30394A), CircleShape)
            .pointerInput(key) {
                detectTapGestures(onPress = {
                    synchronized(lock) { core.nativeSetButton(key, true) }
                    tryAwaitRelease()
                    synchronized(lock) { core.nativeSetButton(key, false) }
                })
            },
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, fontSize = if (wide) 10.sp else 17.sp)
    }
}
