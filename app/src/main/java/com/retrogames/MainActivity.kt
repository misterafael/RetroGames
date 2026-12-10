package com.retrogames

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipInputStream
import com.github.junrar.Junrar
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import com.google.firebase.messaging.FirebaseMessaging

private data class StorageCategory(val key: String, val title: String, val description: String)
private val storageCategories = listOf(
    StorageCategory("games_location", "Jogos", "ROMs e arquivos dos jogos."),
    StorageCategory("saves_location", "Saves e partidas", "Partidas salvas, estados e backups."),
    StorageCategory("core_location", "Núcleos (cores)", "Arquivos dos núcleos de emulação."),
    StorageCategory("emulators_location", "Emuladores", "Arquivos e componentes dos emuladores."),
    StorageCategory("config_location", "Configurações", "Perfis, controles e preferências."),
    StorageCategory("auxiliary_location", "Arquivos auxiliares", "Arquivos adicionais, capas, miniaturas e dados de apoio.")
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        BuiltInEngineRegistration.register(applicationContext)
        BuiltInEngineRegistration.register(applicationContext)
        val openedFromUpdateNotification = intent?.action == "OPEN_RETROGAMES_UPDATE"
        CoreCatalogBackgroundSync.scheduleIfConfigured(applicationContext)
        val updateTopic = if (BuildConfig.UPDATE_CHANNEL == "test") "retrogames-test" else "retrogames-public"
        val updatePreferences = getSharedPreferences("retrogames_updates", MODE_PRIVATE)
        val previousTopic = updatePreferences.getString("update_topic", null)
        if (previousTopic != null && previousTopic != updateTopic) {
            FirebaseMessaging.getInstance().unsubscribeFromTopic(previousTopic)
        }
        FirebaseMessaging.getInstance().subscribeToTopic(updateTopic)
        updatePreferences.edit().putString("update_topic", updateTopic).apply()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 4101)
        }
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Color(0xFF72E0B5), secondary = Color(0xFFFFC857),
                background = Color(0xFF10131C), surface = Color(0xFF1B2030)
            )) { RetroGamesApp(); AppUpdateChecker(startDownloadOnOpen = openedFromUpdateNotification) }
        }
    }
}

@Composable
private fun RetroGamesApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("retrogames_storage", 0) }
    var storageReady by remember { mutableStateOf(false) }
    var selectedGameForPlayer by remember { mutableStateOf<GameEntry?>(null) }
    var selectedPlatformId by remember { mutableStateOf<String?>(null) }
    var showAdminLogin by remember { mutableStateOf(false) }
    var showAdminHome by remember { mutableStateOf(false) }

    // Usa automaticamente o destino já configurado. Em instalações novas,
    // cria a estrutura interna sem pedir que a pessoa escolha ou gerencie pastas.
    LaunchedEffect(Unit) {
        val currentLocation = prefs.getString("games_location", "").orEmpty()
        if (currentLocation.isBlank()) {
            prefs.edit().apply {
                storageCategories.forEach { putString(it.key, "internal") }
                apply()
            }
        } else {
            prefs.edit().apply {
                storageCategories.forEach { category ->
                    if (prefs.getString(category.key, null).isNullOrBlank()) {
                        putString(category.key, currentLocation)
                    }
                }
                apply()
            }
        }
        storageReady = RetroGamesStorage.initialize(context)
    }

    if (!storageReady) {
        Surface(Modifier.fillMaxSize(), color = Color(0xFF10131C)) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Preparando o RetroGames...", color = Color.White)
            }
        }
    } else if (showAdminHome) {
        OwnerAdminHome(
            onSignOut = { RetroGamesAuth.signOut(); showAdminHome = false },
            onBack = { showAdminHome = false }
        )
    } else if (showAdminLogin) {
        AdminLoginScreen(
            onVerifiedOwner = { showAdminLogin = false; showAdminHome = true },
            onBack = { showAdminLogin = false }
        )
    } else if (selectedGameForPlayer != null) {
        val game = selectedGameForPlayer!!
        val route = InAppPlayerRouteResolver.resolve(context, game.name, selectedPlatformId)
        when (route) {
            InAppPlayerRoute.SameBoy -> SameBoyPlayerScreen(
                gameUri = game.uri, gameName = game.name,
                onBack = { selectedGameForPlayer = null; selectedPlatformId = null }
            )
            InAppPlayerRoute.Gba -> GbaPlayerScreen(
                gameUri = game.uri, gameName = game.name,
                onBack = { selectedGameForPlayer = null; selectedPlatformId = null }
            )
            is InAppPlayerRoute.ChoosePlatform -> PlatformSelectionScreen(
                gameName = game.name,
                candidates = route.candidates,
                onSelect = { selectedPlatformId = it.id },
                onBack = { selectedGameForPlayer = null; selectedPlatformId = null }
            )
            is InAppPlayerRoute.Unsupported -> UnsupportedInternalEngineScreen(
                gameName = game.name,
                detectedSystem = route.platform?.displayName ?: game.system,
                onBack = { selectedGameForPlayer = null; selectedPlatformId = null }
            )
        }
    } else {
        RetroGamesHome(
            onLaunchGame = { selectedGameForPlayer = it; selectedPlatformId = null },
            onOpenAdmin = { showAdminLogin = true }
        )
    }
}

@Composable
private fun OwnerAdminHome(onSignOut: () -> Unit, onBack: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = Color(0xFF10131C)) {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("RETROGAMES", color = Color(0xFF72E0B5), fontSize = 13.sp,
                fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
            Text("Acesso do proprietário confirmado", color = Color.White,
                fontSize = 21.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 18.dp))
            Text("A autenticação e a verificação do proprietário foram concluídas. A área de convites e aprovação de administradores será adicionada na próxima etapa.",
                color = Color(0xFFB8C0D4), modifier = Modifier.padding(top = 14.dp))
            Button(onClick = onSignOut, modifier = Modifier.fillMaxWidth().padding(top = 22.dp)) {
                Text("Sair da conta administrativa")
            }
            TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Voltar") }
        }
    }
}

@Composable
private fun PlatformSelectionScreen(
    gameName: String,
    candidates: List<RetroPlatform>,
    onSelect: (RetroPlatform) -> Unit,
    onBack: () -> Unit
) {
    Surface(Modifier.fillMaxSize(), color = Color(0xFF10131C)) {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("IDENTIFICAR JOGO", color = Color(0xFF72E0B5), fontSize = 13.sp,
                fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            Text(gameName, color = Color.White, fontSize = 18.sp,
                modifier = Modifier.padding(top = 14.dp))
            Text(
                "Este formato pode pertencer a mais de um sistema. Escolha a plataforma correta para continuar.",
                color = Color(0xFFB8C0D4), modifier = Modifier.padding(vertical = 14.dp)
            )
            candidates.forEach { platform ->
                Button(
                    onClick = { onSelect(platform) },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
                ) { Text(platform.displayName) }
            }
            TextButton(onClick = onBack) { Text("Voltar") }
        }
    }
}

@Composable
private fun UnsupportedInternalEngineScreen(
    gameName: String,
    detectedSystem: String,
    onBack: () -> Unit
) {
    Surface(Modifier.fillMaxSize(), color = Color(0xFF10131C)) {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("RETROGAMES", color = Color(0xFF72E0B5), fontSize = 13.sp,
                fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
            Text("Núcleo interno ainda não disponível", color = Color.White,
                fontSize = 21.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 18.dp))
            Text(gameName, color = Color(0xFFB8C0D4), modifier = Modifier.padding(top = 12.dp))
            Text("Sistema identificado: $detectedSystem", color = Color(0xFFB8C0D4),
                modifier = Modifier.padding(top = 8.dp))
            Text(
                "Este console ainda não possui emulador integrado ao RetroGames. O jogo não será enviado para outro aplicativo. Seus arquivos e saves permanecem intactos.",
                color = Color(0xFFB8C0D4), modifier = Modifier.padding(top = 14.dp)
            )
            Button(onClick = onBack, modifier = Modifier.fillMaxWidth().padding(top = 22.dp)) {
                Text("Voltar")
            }
        }
    }
}

@Composable
private fun StorageSetupScreen(
    selectedLocation: String,
    isEditing: Boolean,
    storageError: String,
    onInternal: () -> Unit,
    onExternal: () -> Unit,
    onCancel: () -> Unit
) {
    val ready = selectedLocation.isNotBlank()
    Surface(Modifier.fillMaxSize(), color = Color(0xFF10131C)) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("RETROGAMES", color = Color(0xFF72E0B5), fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
            Text(if (isEditing) "Alterar armazenamento" else "Onde deseja guardar seus arquivos?", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 14.dp))
            Text("Escolha um único dispositivo. O RetroGames criará nele a pasta RetroGames e, dentro dela, as pastas Jogos, Saves, Emuladores, Núcleos, Configurações e Arquivos auxiliares. O aplicativo continuará instalado na memória interna.", color = Color(0xFFB8C0D4), fontSize = 14.sp, modifier = Modifier.padding(top = 12.dp, bottom = 22.dp))
            Button(onClick = onInternal, modifier = Modifier.fillMaxWidth()) { Text("Memória interna do aparelho") }
            OutlinedButton(onClick = onExternal, modifier = Modifier.fillMaxWidth()) { Text("Cartão SD ou USB / pendrive") }
            Text(when { selectedLocation == "internal" -> "Local escolhido: memória interna"; selectedLocation.isNotBlank() -> "Local externo escolhido"; else -> "Escolha onde criar as pastas" }, color = if (ready) Color(0xFF72E0B5) else Color(0xFFFFC857), fontSize = 13.sp, modifier = Modifier.padding(top = 14.dp, bottom = 18.dp))
            Text("Ao escolher o local e autorizar o acesso, as pastas serão criadas automaticamente.", color = Color(0xFFB8C0D4), fontSize = 12.sp)
            if (storageError.isNotBlank()) Text(storageError, color = Color(0xFFFF8A80), fontSize = 13.sp)
            if (isEditing) TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Cancelar") }
        }
    }
}

private data class GameEntry(val name: String, val location: String, val size: String, val system: String, val uri: Uri)
private val supportedGameExtensions = setOf(
    "zip", "7z", "rar", "iso", "cue", "chd", "bin", "rom",
    "nes", "fds", "sfc", "smc", "gb", "gbc", "gba", "n64", "z64", "v64", "nds", "3ds", "3dsx", "gcm", "rvz", "ciso", "wbfs",
    "sms", "gg", "md", "gen", "32x", "cdi", "gdi",
    "a26", "a52", "a78", "lnx", "j64", "jag",
    "cso", "pbp", "vpk", "pkg", "rap", "xiso", "xex",
    "pce", "ws", "wsc", "mx1", "mx2", "dsk", "d64", "t64", "tap", "crt", "adf", "hdf", "lha",
    "exe", "com", "bat", "img"
)

private fun systemForExtension(extension: String): String = when (extension.lowercase()) {
    "nes", "fds" -> "Nintendo / NES"
    "sfc", "smc" -> "Super Nintendo"
    "gb", "gbc" -> "Game Boy"
    "gba" -> "Game Boy Advance"
    "n64", "z64", "v64" -> "Nintendo 64"
    "nds" -> "Nintendo DS"
    "3ds", "3dsx" -> "Nintendo 3DS"
    "gcm", "rvz", "ciso", "wbfs" -> "Nintendo GameCube / Wii"
    "sms" -> "Sega Master System"
    "gg" -> "Sega Game Gear"
    "md", "gen" -> "Mega Drive"
    "32x" -> "Sega 32X"
    "cdi", "gdi" -> "Sega Dreamcast"
    "a26" -> "Atari 2600"
    "a52" -> "Atari 5200"
    "a78" -> "Atari 7800"
    "lnx" -> "Atari Lynx"
    "j64", "jag" -> "Atari Jaguar"
    "vpk" -> "PlayStation Vita"
    "cso", "pbp" -> "PlayStation Portable"
    "xiso", "xex" -> "Xbox"
    "pce" -> "PC Engine"
    "ws" -> "WonderSwan"
    "wsc" -> "WonderSwan Color"
    "mx1", "mx2" -> "MSX"
    "d64", "t64", "tap", "crt" -> "Commodore 64"
    "adf", "hdf", "lha" -> "Commodore Amiga"
    "exe", "com", "bat" -> "MS-DOS / PC clássico"
    "iso", "cue", "chd", "bin", "rom", "img", "pkg", "rap" -> "Imagem de disco / ROM — identificar plataforma"
    "zip", "7z", "rar" -> "Arquivo compactado — identificar conteúdo"
    "dsk" -> "Disco de computador — identificar sistema"
    else -> "Outros formatos / Arcade"
}

private fun systemForGameFile(context: android.content.Context, file: StoredFile): String {
    val extension = file.name.substringAfterLast('.', "").lowercase()
    if (extension !in setOf("zip", "7z", "rar")) return systemForExtension(extension)
    val name = file.name.lowercase()
    val guessed = when {
        listOf("nes", "nintendo").any { name.contains(it) } -> "Nintendo / NES"
        listOf("snes", "super-nintendo", "super nintendo").any { name.contains(it) } -> "Super Nintendo"
        listOf("gba", "gameboy-advance", "game boy advance").any { name.contains(it) } -> "Game Boy Advance"
        listOf("gbc", "gameboy-color", "game boy color").any { name.contains(it) } -> "Game Boy"
        listOf("n64", "nintendo64", "nintendo 64").any { name.contains(it) } -> "Nintendo 64"
        listOf("megadrive", "mega-drive", "mega drive", "genesis").any { name.contains(it) } -> "Mega Drive"
        listOf("playstation", "ps1", "psx").any { name.contains(it) } -> "PlayStation e discos"
        else -> null
    }
    if (guessed != null) return guessed

    return runCatching {
        when (extension) {
            "zip" -> context.contentResolver.openInputStream(file.uri)?.use { input ->
                ZipInputStream(input).use { zip ->
                    val entries = mutableListOf<String>()
                    var entry = zip.nextEntry
                    while (entry != null && entries.size < 500) {
                        if (!entry.isDirectory) entries.add(entry.name)
                        entry = zip.nextEntry
                    }
                    identifySystemFromEntries(entries)
                }
            }
            "7z", "rar" -> {
                val temp = File.createTempFile("retrogames_scan_", ".$extension", context.cacheDir)
                try {
                    context.contentResolver.openInputStream(file.uri)?.use { input ->
                        temp.outputStream().use { output -> input.copyTo(output) }
                    } ?: error("Não foi possível ler o arquivo compactado")
                    val entries = when (extension) {
                        "7z" -> SevenZFile(temp).use { archive ->
                            val names = mutableListOf<String>()
                            var entry = archive.nextEntry
                            while (entry != null && names.size < 500) {
                                if (!entry.isDirectory) names.add(entry.name)
                                entry = archive.nextEntry
                            }
                            names
                        }
                        else -> Junrar.getContentsDescription(temp).take(500).map { it.path }
                    }
                    identifySystemFromEntries(entries)
                } finally {
                    temp.delete()
                }
            }
            else -> null
        } ?: "Arquivo compactado — conteúdo não identificado"
    }.getOrDefault("Arquivo compactado — conteúdo não identificado")
}

private fun identifySystemFromEntries(entries: List<String>): String {
    val detectedSystems = entries.asSequence()
        .map { it.substringAfterLast('.', "").lowercase() }
        .filter { it in supportedGameExtensions && it !in setOf("zip", "7z", "rar") }
        .map(::systemForExtension)
        .distinct()
        .toList()

    if (detectedSystems.isEmpty()) {
        return "Arquivo compactado — conteúdo não identificado"
    }

    // Extensões genéricas como .bin e .rom não devem sobrepor uma plataforma
    // identificada por extensões mais específicas no mesmo arquivo.
    val specificSystems = detectedSystems.filterNot { it == "Outros formatos / Arcade" }
    return when (specificSystems.size) {
        0 -> "Outros formatos / Arcade"
        1 -> specificSystems.first()
        else -> "Arquivo compactado — múltiplas plataformas"
    }
}

private fun readableSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
    bytes < 1024L * 1024L * 1024L -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    else -> "%.2f GB".format(bytes / (1024.0 * 1024.0 * 1024.0))
}

private fun loadGames(context: android.content.Context): List<GameEntry> =
    RetroGamesStorage.listFiles(context, "games_location")
        .filter { it.name.substringAfterLast('.', "").lowercase() in supportedGameExtensions }
        .map { file ->
            val extension = file.name.substringAfterLast('.', "").lowercase()
            GameEntry(file.name, file.source, readableSize(file.sizeBytes), systemForGameFile(context, file), file.uri)
        }
        .sortedWith(compareBy<GameEntry> { it.system }.thenBy { it.name.lowercase() })

private val saveExtensions = setOf("sav", "srm", "state", "state1", "state2", "mcr", "mcd", "eep", "fla", "nv")
private val auxiliaryExtensions = setOf("png", "jpg", "jpeg", "webp", "json", "xml", "db", "txt", "ini")

private fun countFiles(context: android.content.Context, key: String, extensions: Set<String>): Int =
    RetroGamesStorage.listFiles(context, key).count {
        it.name.substringAfterLast('.', "").lowercase() in extensions
    }

private fun openSaveFile(context: android.content.Context, file: StoredFile) {
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(file.uri, "application/octet-stream")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching {
        context.startActivity(Intent.createChooser(intent, "Enviar partida para um emulador compatível"))
    }
}

@Composable
private fun StorageSummaryCard(title: String, count: Int, modifier: Modifier = Modifier) {
    Card(modifier, shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1B2030))) {
        Column(Modifier.padding(14.dp)) {
            Text(title, color = Color(0xFFADB7CB), fontSize = 12.sp)
            Text(count.toString(), color = Color(0xFF72E0B5), fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
    }
}
@Composable
private fun RetroGamesHome(onLaunchGame: (GameEntry) -> Unit, onOpenAdmin: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var refreshToken by remember { mutableStateOf(0) }
    val games = remember(refreshToken) { loadGames(context) }
    var searchQuery by remember { mutableStateOf("") }
    var remoteGames by remember { mutableStateOf<List<CatalogGame>>(emptyList()) }
    var catalogLoading by remember { mutableStateOf(false) }
    var downloadingSlug by remember { mutableStateOf<String?>(null) }
    var downloadStatus by remember { mutableStateOf("") }
    var logoTapCount by remember { mutableIntStateOf(0) }

    LaunchedEffect(searchQuery) {
        val query = searchQuery.trim()
        if (query.isBlank()) {
            remoteGames = emptyList()
            catalogLoading = false
        } else {
            kotlinx.coroutines.delay(350)
            catalogLoading = true
            remoteGames = withContext(Dispatchers.IO) { GameCatalog.search(query) }
            catalogLoading = false
        }
    }

    fun play(game: GameEntry) {
        // Todo jogo passa pelo fluxo interno. Sistemas sem núcleo integrado
        // exibem um aviso no próprio app; nunca abrimos outro emulador.
        onLaunchGame(game)
    }

    val localResults = if (searchQuery.isBlank()) emptyList() else games.filter {
        it.name.substringBeforeLast(".", it.name).contains(searchQuery.trim(), ignoreCase = true)
    }
    val shownLocalGames = if (searchQuery.isBlank()) games else localResults
    val remoteOnly = remoteGames.filterNot { remote ->
        games.any { local ->
            local.name.substringBeforeLast(".", local.name).equals(remote.title, ignoreCase = true) ||
                local.name.equals(remote.filename.substringAfterLast('/'), ignoreCase = true)
        }
    }
    val totalShown = (shownLocalGames.size + remoteOnly.size).coerceAtMost(4)

    Surface(Modifier.fillMaxSize(), color = Color(0xFF10131C)) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text(
                    "RETROGAMES", color = Color(0xFF72E0B5), fontSize = 13.sp,
                    fontWeight = FontWeight.Bold, letterSpacing = 3.sp,
                    modifier = Modifier.clickable {
                        logoTapCount++
                        if (logoTapCount >= 7) {
                            logoTapCount = 0
                            onOpenAdmin()
                        }
                    }
                )
            }
            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it; downloadStatus = "" },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("Digite o nome do jogo") },
                    label = { Text("Pesquisar jogo") }
                )
            }
            if (searchQuery.isNotBlank()) {
                item {
                    Text(
                        when {
                            catalogLoading -> "Pesquisando..."
                            totalShown > 0 -> "$totalShown resultado(s)"
                            else -> "Nenhum jogo encontrado"
                        },
                        color = Color(0xFFADB7CB), fontSize = 12.sp
                    )
                }
                items(shownLocalGames.take(4), key = { "local:" + it.uri.toString() }) { game ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(game.name.substringBeforeLast(".", game.name), color = Color.White,
                            modifier = Modifier.weight(1f), fontWeight = FontWeight.Medium)
                        Button(onClick = { play(game) }) { Text("Jogar") }
                    }
                }
                items(remoteOnly.take((4 - shownLocalGames.size).coerceAtLeast(0)), key = { "remote:" + it.slug }) { remote ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(remote.title, color = Color.White,
                            modifier = Modifier.weight(1f), fontWeight = FontWeight.Medium)
                        val downloadedGame = games.firstOrNull {
                            it.name.equals(remote.filename.substringAfterLast('/'), ignoreCase = true)
                        }
                        if (downloadedGame != null) {
                            Button(onClick = { play(downloadedGame) }) { Text("Jogar") }
                        } else {
                            Button(
                                enabled = downloadingSlug == null,
                                onClick = {
                                    downloadingSlug = remote.slug
                                    downloadStatus = ""
                                    scope.launch {
                                        val result = withContext(Dispatchers.IO) {
                                            RetroGamesStorage.downloadGame(context, remote.downloadUrl, remote.filename)
                                        }
                                        downloadingSlug = null
                                        if (result != null) {
                                            downloadStatus = "Download concluído"
                                            refreshToken++
                                        } else {
                                            downloadStatus = "Falha no download"
                                        }
                                    }
                                }
                            ) { Text(if (downloadingSlug == remote.slug) "Baixando..." else "Baixar") }
                        }
                    }
                }
                if (downloadStatus.isNotBlank()) {
                    item { Text(downloadStatus, color = Color(0xFFADB7CB), fontSize = 12.sp) }
                }
            } else {
                if (games.isEmpty()) {
                    item { Text("Sua biblioteca está vazia.", color = Color(0xFFADB7CB), fontSize = 13.sp) }
                } else {
                    items(games, key = { it.uri.toString() }) { game ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(game.name.substringBeforeLast(".", game.name), color = Color.White,
                                modifier = Modifier.weight(1f), fontWeight = FontWeight.Medium)
                            Button(onClick = { play(game) }) { Text("Jogar") }
                        }
                    }
                }
            }
        }
    }
}

