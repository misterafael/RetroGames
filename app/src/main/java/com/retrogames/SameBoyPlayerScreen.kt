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
    var ready by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var frameBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var romBytesForSave by remember { mutableStateOf<ByteArray?>(null) }
    val latestReady by rememberUpdatedState(ready)
    val latestRomBytes by rememberUpdatedState(romBytesForSave)
    val lifecycleOwner = LocalLifecycleOwner.current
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
            if (event == Lifecycle.Event.ON_PAUSE) saveBattery()
        }
        lifecycleOwner?.lifecycle?.addObserver(observer)
        onDispose {
            lifecycleOwner?.lifecycle?.removeObserver(observer)
            saveBattery()
            synchronized(lock) { core.nativeClose() }
        }
    }

    LaunchedEffect(gameUri) {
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
        val loaded = withContext(Dispatchers.Default) {
            synchronized(lock) {
                val gameLoaded = core.nativeLoadGame(rom)
                if (gameLoaded && existingSave != null) core.nativeLoadBatterySave(existingSave)
                gameLoaded
            }
        }
        ready = loaded
        loading = false
        if (!loaded) error = "O núcleo não conseguiu carregar este arquivo. Verifique se a ROM é GB ou GBC válida."
    }

    LaunchedEffect(ready) {
        if (ready) {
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
                    val audio = core.nativeReadAudio(2048)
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

    LaunchedEffect(ready) {
        if (ready) {
            while (true) {
                val pixels = withContext(Dispatchers.Default) {
                    synchronized(lock) {
                        core.nativeRunFrame()
                        core.nativeGetFrame()
                    }
                }
                if (pixels != null && pixels.size == 160 * 144) {
                    frameBitmap = Bitmap.createBitmap(pixels, 160, 144, Bitmap.Config.ARGB_8888)
                }
                delay(16)
            }
        }
    }

    // Mapeamento padrão amplo para controles Android, USB e Bluetooth.
    // Botões extras X/Y funcionam como alternativas para A/B em controles de layouts distintos.
    fun keyForAndroid(code: Int): Int? = when (code) {
        KeyEvent.KEYCODE_DPAD_RIGHT -> 0
        KeyEvent.KEYCODE_DPAD_LEFT -> 1
        KeyEvent.KEYCODE_DPAD_UP -> 2
        KeyEvent.KEYCODE_DPAD_DOWN -> 3
        KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_Z -> 4
        KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_X -> 5
        KeyEvent.KEYCODE_BUTTON_SELECT, KeyEvent.KEYCODE_SHIFT_LEFT,
        KeyEvent.KEYCODE_BUTTON_THUMBL -> 6
        KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_ENTER,
        KeyEvent.KEYCODE_BUTTON_THUMBR -> 7
        KeyEvent.KEYCODE_BUTTON_L1 -> 6
        KeyEvent.KEYCODE_BUTTON_R1 -> 7
        else -> null
    }

    Surface(
        Modifier.fillMaxSize()
            .pointerInteropFilter { motion ->
                val isJoystick = (motion.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
                if (!isJoystick) {
                    false
                } else {
                    if (motion.action == MotionEvent.ACTION_MOVE) {
                        fun axis(primary: Int, hat: Int): Float {
                            val a = motion.getAxisValue(primary)
                            val h = motion.getAxisValue(hat)
                            return if (kotlin.math.abs(h) > kotlin.math.abs(a)) h else a
                        }
                        val x = axis(MotionEvent.AXIS_X, MotionEvent.AXIS_HAT_X)
                        val y = axis(MotionEvent.AXIS_Y, MotionEvent.AXIS_HAT_Y)
                        val next = buildSet {
                            if (x > 0.35f) add(0)
                            if (x < -0.35f) add(1)
                            if (y < -0.35f) add(2)
                            if (y > 0.35f) add(3)
                        }
                        val previous = analogButtons
                        (previous - next).forEach { button ->
                            synchronized(lock) { core.nativeSetButton(button, false) }
                        }
                        (next - previous).forEach { button ->
                            synchronized(lock) { core.nativeSetButton(button, true) }
                        }
                        analogButtons = next
                    }
                    true
                }
            }
            .onPreviewKeyEvent { event ->
                val button = keyForAndroid(event.key.keyCode.toInt())
                if (button == null) false else {
                    synchronized(lock) {
                        core.nativeSetButton(button, event.type == KeyEventType.KeyDown)
                    }
                    true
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
            Box(
                Modifier.fillMaxWidth().weight(1f)
                    .background(Color(0xFF202A2A), androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                    .padding(12.dp),
                contentAlignment = Alignment.Center
            ) {
                when {
                    loading -> CircularProgressIndicator(color = playerAccent)
                    error != null -> Text(error!!, color = Color(0xFFFFC857))
                    frameBitmap != null -> Image(
                        bitmap = frameBitmap!!.asImageBitmap(),
                        contentDescription = "Tela do jogo $gameName",
                        modifier = Modifier.fillMaxWidth().aspectRatio(160f / 144f)
                    )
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
