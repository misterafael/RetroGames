package com.retrogames

import android.content.Context
import android.graphics.Bitmap
import android.hardware.input.InputManager
import android.view.InputDevice
import android.view.MotionEvent
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.view.KeyEvent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.launch

private val gbaBackground = Color(0xFF10131C)
private val gbaAccent = Color(0xFF72E0B5)
private val gbaSaveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/** Tela interna inicial do Game Boy Advance. Toda chamada JNI é serializada pelo lock. */
@Composable
fun GbaPlayerScreen(
    gameUri: android.net.Uri,
    gameName: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val hostView = LocalView.current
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
    val lifecycleOwner = LocalLifecycleOwner.current
    var isForeground by remember { mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    val core = remember { GbaNative() }
    val lock = remember { Any() }
    var sessionAcquired by remember { mutableStateOf(false) }
    val pixels = remember { IntArray(240 * 160) }
    val audioSamples = remember { ShortArray(4096) }
    var audioTrack by remember { mutableStateOf<AudioTrack?>(null) }
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var frameVersion by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var ready by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var pressed by remember { mutableStateOf(setOf<Int>()) }
    var physicalKeyButtons by remember { mutableStateOf(setOf<Int>()) }
    var analogButtons by remember { mutableStateOf(setOf<Int>()) }
    var appliedPhysicalButtons by remember { mutableStateOf(setOf<Int>()) }

    DisposableEffect(inputManager) {
        val listener = object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(deviceId: Int) {
                hasPhysicalController = connectedGamepad()
            }
            override fun onInputDeviceRemoved(deviceId: Int) {
                hasPhysicalController = connectedGamepad()
                physicalKeyButtons = emptySet()
                analogButtons = emptySet()
                appliedPhysicalButtons.forEach { button ->
                    synchronized(lock) { if (ready) core.nativeSetButton(button, false) }
                }
                appliedPhysicalButtons = emptySet()
            }
            override fun onInputDeviceChanged(deviceId: Int) {
                hasPhysicalController = connectedGamepad()
            }
        }
        inputManager.registerInputDeviceListener(listener, null)
        hasPhysicalController = connectedGamepad()
        onDispose { inputManager.unregisterInputDeviceListener(listener) }
    }
    var romBytesForSave by remember { mutableStateOf<ByteArray?>(null) }
    var showSavePrompt by remember { mutableStateOf(false) }
    var saveDecision by remember { mutableStateOf<Boolean?>(null) }
    val latestReady by rememberUpdatedState(ready)
    val latestRomBytes by rememberUpdatedState(romBytesForSave)

    fun saveBatteryNow() {
        val rom = latestRomBytes ?: return
        val save = synchronized(lock) {
            if (latestReady) core.nativeGetBatterySave() else null
        } ?: return
        if (save.isNotEmpty()) {
            gbaSaveScope.launch {
                RetroGamesStorage.writeGbaSave(context.applicationContext, gameName, rom, save)
            }
        }
    }

    DisposableEffect(core, lifecycleOwner) {
        val ownsSession = NativePlayerSessionCoordinator.acquire("mgba", core)
        sessionAcquired = ownsSession
        if (!ownsSession) {
            loading = false
            error = "Já existe uma sessão GBA ativa. Feche a partida atual antes de abrir outra."
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isForeground = true
                Lifecycle.Event.ON_PAUSE -> {
                    isForeground = false
                    saveBatteryNow()
                    physicalKeyButtons = emptySet()
                    analogButtons = emptySet()
                    appliedPhysicalButtons.forEach { button ->
                        synchronized(lock) { if (ready) core.nativeSetButton(button, false) }
                    }
                    appliedPhysicalButtons = emptySet()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            saveBatteryNow()
            audioTrack?.let { track ->
                runCatching { track.pause() }
                runCatching { track.flush() }
                runCatching { track.stop() }
                track.release()
            }
            if (ownsSession) {
                synchronized(lock) { core.nativeClose() }
                NativePlayerSessionCoordinator.release("mgba", core)
            }
        }
    }

    LaunchedEffect(ready, isForeground) {
        if (ready && isForeground) {
            while (true) {
                delay(15_000)
                saveBatteryNow()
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
        val romResult = withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(gameUri)?.use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(32 * 1024)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= 32 * 1024 * 1024) { "ROM GBA excede o limite de 32 MB." }
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray().also {
                        require(it.size >= 0xC0) { "Arquivo pequeno demais para uma ROM GBA." }
                    }
                } ?: error("Não foi possível ler o jogo selecionado.")
            }
        }
        val rom = romResult.getOrElse {
            error = it.message ?: "Falha ao ler a ROM."
            loading = false
            return@LaunchedEffect
        }
        romBytesForSave = rom
        val existingSave = withContext(Dispatchers.IO) {
            RetroGamesStorage.readGbaSave(context.applicationContext, gameName, rom)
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
        if (loaded) {
            bitmap = Bitmap.createBitmap(240, 160, Bitmap.Config.ARGB_8888)
            val sampleRate = withContext(Dispatchers.Default) { synchronized(lock) { core.nativeGetAudioSampleRate() } }
                .takeIf { it in 8_000..192_000 } ?: 32_768
            val minBuffer = AudioTrack.getMinBufferSize(
                sampleRate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuffer > 0) {
                audioTrack = runCatching {
                    AudioTrack(
                        AudioManager.STREAM_MUSIC,
                        sampleRate,
                        AudioFormat.CHANNEL_OUT_STEREO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        maxOf(minBuffer, 8192),
                        AudioTrack.MODE_STREAM
                    ).takeIf { it.state == AudioTrack.STATE_INITIALIZED }?.also { track ->
                        // Playback starts in the foreground-scoped audio coroutine.
                    }
                }.getOrNull()
            }
        }
        ready = loaded
        loading = false
        if (!loaded) error = "O núcleo mGBA não conseguiu carregar esta ROM."
    }

    LaunchedEffect(ready, isForeground) {
        if (ready && isForeground) {
            while (true) {
                val copied = withContext(Dispatchers.Default) {
                    synchronized(lock) {
                        core.nativeRunFrame()
                        core.nativeCopyFrame(pixels)
                    }
                }
                if (copied) {
                    bitmap?.setPixels(pixels, 0, 240, 0, 0, 240, 160)
                    frameVersion++
                }
                delay(16)
            }
        }
    }


    // A leitura/escrita de áudio roda separada do loop de vídeo para que um buffer
    // cheio do AudioTrack não bloqueie a emulação nem a captura de frames.
    LaunchedEffect(ready, isForeground, audioTrack) {
        if (ready && isForeground) {
            val track = audioTrack
            if (track?.state == AudioTrack.STATE_INITIALIZED) {
                try {
                    track.play()
                    while (true) {
                        val sampleCount = withContext(Dispatchers.Default) {
                            synchronized(lock) { core.nativeReadAudio(audioSamples) }
                        }
                        if (sampleCount > 0) {
                            track.write(audioSamples, 0, sampleCount, AudioTrack.WRITE_BLOCKING)
                        } else {
                            delay(4)
                        }
                    }
                } finally {
                    runCatching { track.pause() }
                    runCatching { track.flush() }
                }
            }
        }
    }

    fun setButton(button: Int, down: Boolean) {
        synchronized(lock) { if (ready) core.nativeSetButton(button, down) }
        pressed = if (down) pressed + button else pressed - button
    }

    fun applyPhysicalButtons(keys: Set<Int>, analog: Set<Int>) {
        val combined = keys + analog
        val changed = (appliedPhysicalButtons - combined) + (combined - appliedPhysicalButtons)
        changed.forEach { button ->
            synchronized(lock) { if (ready) core.nativeSetButton(button, button in combined) }
        }
        appliedPhysicalButtons = combined
    }

    DisposableEffect(hostView, core) {
        val listener = android.view.View.OnGenericMotionListener { _, event ->
            val isController = (event.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK ||
                (event.source and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
            if (event.action == MotionEvent.ACTION_MOVE && isController) {
                analogButtons = GbaControllerAxisMapper.directions(
                    x = event.getAxisValue(MotionEvent.AXIS_X),
                    y = event.getAxisValue(MotionEvent.AXIS_Y),
                    hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X),
                    hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
                ) + GbaControllerAxisMapper.buttons(
                    leftTrigger = event.getAxisValue(MotionEvent.AXIS_LTRIGGER),
                    rightTrigger = event.getAxisValue(MotionEvent.AXIS_RTRIGGER),
                    brake = event.getAxisValue(MotionEvent.AXIS_BRAKE),
                    gas = event.getAxisValue(MotionEvent.AXIS_GAS)
                )
                applyPhysicalButtons(physicalKeyButtons, analogButtons)
                true
            } else false
        }
        hostView.setOnGenericMotionListener(listener)
        onDispose {
            hostView.setOnGenericMotionListener(null)
            analogButtons = emptySet()
            physicalKeyButtons = emptySet()
            appliedPhysicalButtons.forEach { button ->
                synchronized(lock) { if (ready) core.nativeSetButton(button, false) }
            }
            appliedPhysicalButtons = emptySet()
        }
    }

    val keyMap = mapOf(
        KeyEvent.KEYCODE_DPAD_RIGHT to GbaNative.BUTTON_RIGHT,
        KeyEvent.KEYCODE_DPAD_LEFT to GbaNative.BUTTON_LEFT,
        KeyEvent.KEYCODE_DPAD_UP to GbaNative.BUTTON_UP,
        KeyEvent.KEYCODE_DPAD_DOWN to GbaNative.BUTTON_DOWN,
        KeyEvent.KEYCODE_BUTTON_A to GbaNative.BUTTON_A,
        KeyEvent.KEYCODE_Z to GbaNative.BUTTON_A,
        KeyEvent.KEYCODE_BUTTON_B to GbaNative.BUTTON_B,
        KeyEvent.KEYCODE_BUTTON_X to GbaNative.BUTTON_A,
        KeyEvent.KEYCODE_BUTTON_Y to GbaNative.BUTTON_B,
        KeyEvent.KEYCODE_X to GbaNative.BUTTON_B,
        KeyEvent.KEYCODE_BUTTON_START to GbaNative.BUTTON_START,
        KeyEvent.KEYCODE_ENTER to GbaNative.BUTTON_START,
        KeyEvent.KEYCODE_BUTTON_SELECT to GbaNative.BUTTON_SELECT,
        KeyEvent.KEYCODE_SHIFT_LEFT to GbaNative.BUTTON_SELECT,
        KeyEvent.KEYCODE_BUTTON_L1 to GbaNative.BUTTON_L,
        KeyEvent.KEYCODE_BUTTON_R1 to GbaNative.BUTTON_R,
        KeyEvent.KEYCODE_BUTTON_L2 to GbaNative.BUTTON_L,
        KeyEvent.KEYCODE_BUTTON_R2 to GbaNative.BUTTON_R,
        KeyEvent.KEYCODE_BUTTON_THUMBL to GbaNative.BUTTON_L,
        KeyEvent.KEYCODE_BUTTON_THUMBR to GbaNative.BUTTON_R
    )

    Surface(
        Modifier.fillMaxSize().onPreviewKeyEvent { event ->
            val button = keyMap[event.key.keyCode.toInt()] ?: return@onPreviewKeyEvent false
            physicalKeyButtons = if (event.type == KeyEventType.KeyDown) {
                physicalKeyButtons + button
            } else {
                physicalKeyButtons - button
            }
            applyPhysicalButtons(physicalKeyButtons, analogButtons)
            true
        }.focusable(),
        color = gbaBackground
    ) {
        Column(
            Modifier.fillMaxSize().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack) { Text("← Biblioteca", color = gbaAccent) }
                Spacer(Modifier.weight(1f))
                Text("GAME BOY ADVANCE", color = gbaAccent, fontSize = 12.sp)
            }
            Text(gameName, color = Color.White, fontSize = 15.sp, maxLines = 1)
            Box(
                Modifier.fillMaxWidth().weight(1f)
                    .background(Color(0xFF202A2A), androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                    .padding(8.dp),
                contentAlignment = Alignment.Center
            ) {
                when {
                    loading -> CircularProgressIndicator(color = gbaAccent)
                    error != null -> Text(error!!, color = Color(0xFFFFC857))
                    bitmap != null -> key(frameVersion) {
                        Image(
                            bitmap = bitmap!!.asImageBitmap(),
                            contentDescription = "Tela do jogo GBA $gameName",
                            modifier = Modifier.fillMaxWidth().aspectRatio(3f / 2f)
                        )
                    }
                }
            }
            if (ready && hasPhysicalController) {
                Text("Controle físico conectado", color = gbaAccent, fontSize = 12.sp)
            }
            if (ready && !hasPhysicalController) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        GbaKey("▲", GbaNative.BUTTON_UP, ::setButton)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            GbaKey("◀", GbaNative.BUTTON_LEFT, ::setButton)
                            GbaKey("▼", GbaNative.BUTTON_DOWN, ::setButton)
                            GbaKey("▶", GbaNative.BUTTON_RIGHT, ::setButton)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GbaKey("SELECT", GbaNative.BUTTON_SELECT, ::setButton, wide = true)
                        GbaKey("START", GbaNative.BUTTON_START, ::setButton, wide = true)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        GbaKey("B", GbaNative.BUTTON_B, ::setButton, round = true)
                        GbaKey("A", GbaNative.BUTTON_A, ::setButton, round = true)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    GbaKey("L", GbaNative.BUTTON_L, ::setButton)
                    Spacer(Modifier.width(8.dp))
                    GbaKey("R", GbaNative.BUTTON_R, ::setButton)
                }
                Text("Controles virtuais", color = Color(0xFFADB7CB), fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun GbaKey(
    label: String,
    button: Int,
    onButton: (Int, Boolean) -> Unit,
    wide: Boolean = false,
    round: Boolean = false
) {
    Box(
        Modifier
            .then(if (wide) Modifier.width(66.dp) else Modifier.size(if (round) 50.dp else 42.dp))
            .height(if (wide) 36.dp else if (round) 50.dp else 42.dp)
            .background(if (round) Color(0xFF4B2944) else Color(0xFF30394A), CircleShape)
            .pointerInput(button) {
                detectTapGestures(onPress = {
                    onButton(button, true)
                    tryAwaitRelease()
                    onButton(button, false)
                })
            },
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, fontSize = if (wide) 9.sp else 15.sp)
    }
}
