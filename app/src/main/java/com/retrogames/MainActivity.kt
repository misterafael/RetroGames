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
        val openedFromUpdateNotification = intent?.action == "OPEN_RETROGAMES_UPDATE"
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
    var setupComplete by remember { mutableStateOf(prefs.getBoolean("setup_complete", false)) }
    var editingLocations by remember { mutableStateOf(false) }
    var showingEmulators by remember { mutableStateOf(false) }
    var selectedGameForPlayer by remember { mutableStateOf<GameEntry?>(null) }
    var selectedLocation by remember {
        mutableStateOf(prefs.getString("games_location", "") ?: "")
    }
    var storageError by remember { mutableStateOf("") }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            val permissionGranted = runCatching {
                context.contentResolver.takePersistableUriPermission(uri, flags)
                true
            }.getOrDefault(false)
            if (!permissionGranted) {
                storageError = "Não foi possível autorizar a gravação nesse local. Escolha a pasta novamente e confirme Permitir."
            } else {
                val previous = selectedLocation
                selectedLocation = uri.toString()
                val edit = prefs.edit()
                storageCategories.forEach { edit.putString(it.key, selectedLocation) }
                edit.apply()
                val created = RetroGamesStorage.initialize(context)
                if (created) {
                    prefs.edit().putBoolean("setup_complete", true).apply()
                    setupComplete = true
                    editingLocations = false
                    storageError = ""
                } else {
                    selectedLocation = previous
                    prefs.edit().putBoolean("setup_complete", false).apply()
                    storageError = "O Android não permitiu criar ou validar todas as pastas. Escolha uma pasta do cartão/USB com permissão de gravação."
                }
            }
        }
    }

    if (!setupComplete || editingLocations) {
        StorageSetupScreen(
            selectedLocation = selectedLocation,
            isEditing = setupComplete,
            storageError = storageError,
            onInternal = {
                val previous = selectedLocation
                selectedLocation = "internal"
                val edit = prefs.edit()
                storageCategories.forEach { edit.putString(it.key, selectedLocation) }
                edit.apply()
                if (RetroGamesStorage.initialize(context)) {
                    prefs.edit().putBoolean("setup_complete", true).apply()
                    setupComplete = true
                    editingLocations = false
                    storageError = ""
                } else {
                    selectedLocation = previous
                    prefs.edit().putBoolean("setup_complete", false).apply()
                    storageError = "Não foi possível criar a estrutura de pastas na memória interna. Verifique o espaço disponível e tente novamente."
                }
            },
            onExternal = { folderPicker.launch(null) },
            onCancel = { editingLocations = false }
        )
    } else if (selectedGameForPlayer != null) {
        val game = selectedGameForPlayer!!
        when (game.name.substringAfterLast(".", "").lowercase()) {
            "gba" -> GbaPlayerScreen(
                gameUri = game.uri,
                gameName = game.name,
                onBack = { selectedGameForPlayer = null }
            )
            "gb", "gbc" -> SameBoyPlayerScreen(
                gameUri = game.uri,
                gameName = game.name,
                onBack = { selectedGameForPlayer = null }
            )
            else -> UnsupportedInternalCoreScreen(
                gameName = game.name,
                systemName = game.system,
                onBack = { selectedGameForPlayer = null }
            )
        }
    } else if (showingEmulators) {
        EmulatorManagerScreen(onBack = { showingEmulators = false })
    } else {
        RetroGamesHome(onOpenStorage = { editingLocations = true }, onOpenEmulators = { showingEmulators = true }, onLaunchGame = { selectedGameForPlayer = it })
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

@Composable
private fun UnsupportedInternalCoreScreen(
    gameName: String,
    systemName: String,
    onBack: () -> Unit
) {
    Surface(Modifier.fillMaxSize(), color = Color(0xFF10131C)) {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("RETROGAMES", color = Color(0xFF72E0B5), fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
            Text("Núcleo ainda não disponível", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 18.dp))
            Text(gameName, color = Color(0xFF72E0B5), fontSize = 15.sp, modifier = Modifier.padding(top = 12.dp))
            Text(
                "O jogo foi identificado como $systemName, mas esse sistema ainda não possui um núcleo interno integrado. O RetroGames não abrirá outro aplicativo nem pedirá que você escolha um emulador.",
                color = Color(0xFFB8C0D4), fontSize = 14.sp, modifier = Modifier.padding(top = 12.dp, bottom = 24.dp)
            )
            Button(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Voltar aos jogos") }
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
private fun RetroGamesHome(onOpenStorage: () -> Unit, onOpenEmulators: () -> Unit, onLaunchGame: (GameEntry) -> Unit) {
    val context = LocalContext.current
    var refreshToken by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    var importStatus by remember { mutableStateOf("Adicione jogos; todos serão copiados diretamente para a pasta Jogos.") }
    var importing by remember { mutableStateOf(false) }
    var importingFolder by remember { mutableStateOf(false) }
    val gamePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            importing = true
            scope.launch {
                val result = withContext(Dispatchers.IO) { uris.mapNotNull { RetroGamesStorage.importGame(context, it) } }
                importing = false
                importStatus = "${result.size} arquivo(s) importado(s) diretamente para Jogos."
                refreshToken++
            }
        }
    }
    val gameFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }
            importingFolder = true
            scope.launch {
                val copied = withContext(Dispatchers.IO) {
                    RetroGamesStorage.importGamesFromTree(context, uri)
                }
                importingFolder = false
                importStatus = "$copied jogo(s) importado(s) da pasta escolhida. Os originais foram mantidos."
                refreshToken++
            }
        }
    }
    val games = remember(refreshToken) { loadGames(context) }
    val prefsHome = remember { context.getSharedPreferences("retrogames_home", 0) }
    var searchQuery by remember { mutableStateOf("") }
    var remoteGames by remember { mutableStateOf<List<CatalogGame>>(emptyList()) }
    var catalogLoading by remember { mutableStateOf(false) }
    var downloadingSlug by remember { mutableStateOf<String?>(null) }
    var downloadStatus by remember { mutableStateOf("") }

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
    var favoritesExpanded by remember { mutableStateOf(true) }
    val favoriteIds = remember {
        mutableStateListOf<String>().apply { addAll(prefsHome.getStringSet("favorite_game_ids", emptySet()).orEmpty()) }
    }
    val recentIds = remember {
        mutableStateListOf<String>().apply {
            addAll(prefsHome.getString("recent_game_ids", "").orEmpty().split("\n").filter { it.isNotBlank() }.take(4))
        }
    }
    fun gameId(game: GameEntry) = game.uri.toString()
    fun toggleFavorite(game: GameEntry) {
        val id = gameId(game)
        if (favoriteIds.contains(id)) favoriteIds.remove(id) else favoriteIds.add(id)
        prefsHome.edit().putStringSet("favorite_game_ids", favoriteIds.toSet()).apply()
    }
    fun recordPlayed(game: GameEntry) {
        val id = gameId(game)
        recentIds.remove(id)
        recentIds.add(0, id)
        while (recentIds.size > 4) recentIds.removeAt(recentIds.lastIndex)
        prefsHome.edit().putString("recent_game_ids", recentIds.joinToString("\n")).apply()
    }
    val favoriteGames = games.filter { gameId(it) in favoriteIds }
    val recentGames = recentIds.mapNotNull { id -> games.firstOrNull { gameId(it) == id } }.take(4)
    val localSearchResults = if (searchQuery.isBlank()) emptyList() else games.filter {
        it.name.substringBeforeLast(".", it.name).contains(searchQuery.trim(), ignoreCase = true) ||
            it.system.contains(searchQuery.trim(), ignoreCase = true)
    }
    val groupedGames = if (searchQuery.isBlank()) games.groupBy { it.system }.toList() else emptyList()

    Surface(Modifier.fillMaxSize(), color = Color(0xFF10131C)) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Column(Modifier.padding(top = 16.dp, bottom = 4.dp)) {
                    Text("RETROGAMES", color = Color(0xFF72E0B5), fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                    Text("Sua coleção de clássicos", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
                    Text("Biblioteca organizada por sistema", color = Color(0xFFB8C0D4), fontSize = 14.sp, modifier = Modifier.padding(top = 5.dp))
                }
            }
            item {
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1B2030))) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("BUSCAR JOGOS", color = Color(0xFF72E0B5), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        OutlinedTextField(
                            value = searchQuery, onValueChange = { searchQuery = it },
                            modifier = Modifier.fillMaxWidth(), singleLine = true,
                            placeholder = { Text("Nome do jogo ou console") }, label = { Text("Pesquisar na biblioteca") }
                        )
                        if (searchQuery.isNotBlank()) {
                            Text(
                                when {
                                    catalogLoading -> "Pesquisando jogos..."
                                    localSearchResults.isNotEmpty() || remoteGames.isNotEmpty() ->
                                        "${localSearchResults.size + remoteGames.count { remote -> localSearchResults.none { it.name.substringBeforeLast(".", it.name).equals(remote.title, ignoreCase = true) } }} resultado(s)"
                                    else -> "Nenhum resultado encontrado nas fontes integradas."
                                },
                                color = Color(0xFF72E0B5), fontSize = 12.sp
                            )
                            localSearchResults.forEach { game ->
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(game.name.substringBeforeLast(".", game.name), color = Color.White,
                                        modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                                    Button(onClick = {
                                        recordPlayed(game)
                                        // Todos os jogos entram no fluxo interno do RetroGames.
                                        // Plataformas sem núcleo integrado exibem o aviso interno,
                                        // nunca abrem um seletor de emulador/aplicativo externo.
                                        onLaunchGame(game)
                                    }) { Text("Jogar") }
                                }
                            }
                            remoteGames.filterNot { remote ->
                                localSearchResults.any { local ->
                                    local.name.substringBeforeLast(".", local.name).equals(remote.title, ignoreCase = true)
                                }
                            }.forEach { remote ->
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(remote.title, color = Color.White, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                                    Button(
                                        enabled = downloadingSlug == null,
                                        onClick = {
                                            downloadingSlug = remote.slug
                                            downloadStatus = "Baixando..."
                                            scope.launch {
                                                val result = withContext(Dispatchers.IO) {
                                                    RetroGamesStorage.downloadGame(context, remote.downloadUrl, remote.filename)
                                                }
                                                downloadingSlug = null
                                                downloadStatus = if (result != null) "Jogo salvo em RetroGames/Jogos." else "Não foi possível baixar este arquivo."
                                                refreshToken++
                                            }
                                        }
                                    ) { Text(if (downloadingSlug == remote.slug) "Baixando..." else "Baixar") }
                                }
                            }
                            if (downloadStatus.isNotBlank()) {
                                Text(downloadStatus, color = Color(0xFFADB7CB), fontSize = 11.sp)
                            }
                            if (remoteGames.isEmpty() && !catalogLoading && localSearchResults.isEmpty()) {
                                Text("A busca consulta a biblioteca instalada e o catálogo remoto atualmente integrado. Outros catálogos serão adicionados nas próximas etapas.", color = Color(0xFFADB7CB), fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
            item {
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1B2030))) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("★ FAVORITOS", color = Color(0xFFFFC857), fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            TextButton(onClick = { favoritesExpanded = !favoritesExpanded }) { Text(if (favoritesExpanded) "⌃" else "⌄") }
                        }
                        if (favoritesExpanded) {
                            if (favoriteGames.isEmpty()) Text("Seus jogos favoritos aparecerão aqui.", color = Color(0xFFADB7CB), fontSize = 12.sp)
                            else favoriteGames.forEach { game ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(game.name, color = Color.White, fontWeight = FontWeight.SemiBold)
                                        Text(game.system, color = Color(0xFFADB7CB), fontSize = 11.sp)
                                    }
                                    TextButton(onClick = {
                                        recordPlayed(game)
                                        if (game.name.substringAfterLast(".", "").lowercase() in setOf("gb", "gbc", "gba")) onLaunchGame(game)
                                        else EmulatorManager.openGame(context, game.uri, game.name, game.system)
                                    }) { Text("Jogar") }
                                    TextButton(onClick = { toggleFavorite(game) }) { Text("★") }
                                }
                            }
                        }
                    }
                }
            }
            item {
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1B2030))) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("JOGADOS RECENTEMENTE", color = Color(0xFF72E0B5), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        if (recentGames.isEmpty()) Text("Os quatro últimos jogos que você abrir aparecerão aqui.", color = Color(0xFFADB7CB), fontSize = 12.sp)
                        else recentGames.forEach { game ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(game.name, color = Color.White, fontWeight = FontWeight.SemiBold)
                                    Text(game.system, color = Color(0xFFADB7CB), fontSize = 11.sp)
                                }
                                TextButton(onClick = {
                                    recordPlayed(game)
                                    if (game.name.substringAfterLast(".", "").lowercase() in setOf("gb", "gbc", "gba")) onLaunchGame(game)
                                    else EmulatorManager.openGame(context, game.uri, game.name, game.system)
                                }) { Text("Jogar") }
                            }
                        }
                    }
                }
            }
            item {
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF263A3A))) {
                    Column(Modifier.padding(16.dp)) {
                        Text("ARQUIVOS ENCONTRADOS", color = Color(0xFF72E0B5), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text("${games.size} jogo(s) encontrados", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 5.dp))
                        Text("Os jogos são agrupados pelo formato do arquivo. A execução depende da integração do emulador correspondente.",
                            color = Color(0xFFD5E2DF), fontSize = 12.sp, modifier = Modifier.padding(top = 5.dp))
                    }
                }
            }
            item {
                Button(
                    onClick = { gamePicker.launch(arrayOf("*/*")) },
                    enabled = !importing && !importingFolder,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (importing) "Importando jogos..." else "Adicionar arquivos de jogos")
                }
                OutlinedButton(
                    onClick = { gameFolderPicker.launch(null) },
                    enabled = !importing && !importingFolder,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (importingFolder) "Importando pasta..." else "Importar uma pasta inteira de jogos")
                }
                Text(importStatus, color = Color(0xFFADB7CB), fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { refreshToken++ }, modifier = Modifier.weight(1f)) { Text("Atualizar biblioteca") }
                    OutlinedButton(onClick = onOpenStorage, modifier = Modifier.weight(1f)) { Text("Armazenamento") }
                }
                OutlinedButton(onClick = onOpenEmulators, modifier = Modifier.fillMaxWidth()) { Text("Gerenciar emuladores") }
            }
            if (games.isEmpty()) {
                item {
                    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFF1B2030))) {
                        Column(Modifier.padding(18.dp)) {
                            Text("Nenhum jogo encontrado ainda", color = Color.White, fontWeight = FontWeight.Bold)
                            Text("Coloque seus arquivos na pasta de jogos escolhida e toque em Atualizar biblioteca.",
                                color = Color(0xFFADB7CB), fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                }
            } else {
                items(groupedGames, key = { it.first }) { (system, systemGames) ->
                    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF1B2030))) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("🎮", fontSize = 20.sp)
                                Text(system, color = Color(0xFF72E0B5), fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 9.dp))
                                Spacer(Modifier.weight(1f))
                                Text("${systemGames.size}", color = Color(0xFFADB7CB), fontSize = 12.sp)
                            }
                            systemGames.forEach { game ->
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Column(Modifier.weight(1f)) {
                                        Text(game.name, color = Color.White, fontWeight = FontWeight.SemiBold)
                                        Text("${game.location} • ${game.size}", color = Color(0xFFADB7CB), fontSize = 12.sp)
                                    }
                                    TextButton(onClick = { toggleFavorite(game) }) {
                                        Text(if (favoriteIds.contains(gameId(game))) "★" else "☆", color = Color(0xFFFFC857), fontSize = 20.sp)
                                    }
                                    OutlinedButton(onClick = {
                                        recordPlayed(game)
                                        if (game.name.substringAfterLast(".", "").lowercase() in setOf("gb", "gbc")) onLaunchGame(game)
                                        else EmulatorManager.openGame(context, game.uri, game.name, game.system)
                                    }) { Text("Jogar") }
                                }
                            }
                        }
                    }
                }
            }
            item {
                Text("Todos os jogos ficam juntos na única pasta Jogos. A plataforma é identificada na biblioteca, sem criar subpastas por console.",
                    color = Color(0xFF7F899F), fontSize = 12.sp, modifier = Modifier.padding(vertical = 14.dp))
            }
        }
    }
}


@Composable
private fun EmulatorManagerScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val packages = remember {
        mutableStateMapOf<String, String>().apply {
            EmulatorManager.platforms.forEach { put(it.key, EmulatorManager.packageFor(context, it.key)) }
        }
    }
    Surface(Modifier.fillMaxSize(), color = Color(0xFF10131C)) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Column(Modifier.padding(top = 12.dp, bottom = 4.dp)) {
                    Text("RETROGAMES", color = Color(0xFF72E0B5), fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                    Text("Gerenciar emuladores", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
                    Text(
                        "Escolha um emulador detectado no aparelho ou informe manualmente o pacote Android. A detecção usa nomes conhecidos; se um aplicativo não aparecer, você ainda pode configurá-lo manualmente. Se deixar em branco, o Android mostrará os aplicativos disponíveis ao abrir o jogo.",
                        color = Color(0xFFB8C0D4), fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
            items(EmulatorManager.platforms, key = { it.key }) { platform ->
                val installedApps = remember(platform.key) {
                    EmulatorManager.findInstalledEmulators(context, platform.key)
                }
                Card(
                    Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1B2030))
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(platform.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text(platform.description, color = Color(0xFFADB7CB), fontSize = 12.sp)
                        OutlinedTextField(
                            value = packages[platform.key].orEmpty(),
                            onValueChange = { packages[platform.key] = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("Pacote Android (opcional)") },
                            placeholder = { Text("ex.: nome.do.pacote") }
                        )
                        if (installedApps.isNotEmpty()) {
                            Text("Emuladores detectados neste aparelho", color = Color(0xFF72E0B5), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            installedApps.forEach { app ->
                                OutlinedButton(
                                    onClick = {
                                        packages[platform.key] = app.packageName
                                        EmulatorManager.savePackage(context, platform.key, app.packageName)
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("Usar ${app.label}", maxLines = 1) }
                            }
                        } else {
                            Text("Nenhum emulador conhecido foi detectado. Você ainda pode informar o pacote manualmente ou usar o seletor do Android ao abrir um jogo.",
                                color = Color(0xFFFFC857), fontSize = 12.sp)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { EmulatorManager.savePackage(context, platform.key, packages[platform.key].orEmpty()) },
                                modifier = Modifier.weight(1f)
                            ) { Text("Salvar") }
                            OutlinedButton(
                                onClick = {
                                    packages[platform.key] = ""
                                    EmulatorManager.savePackage(context, platform.key, "")
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text("Limpar associação") }
                        }
                    }
                }
            }
            item {
                Text(
                    "O RetroGames não instala emuladores nem inclui jogos. A associação só direciona a abertura; a compatibilidade depende do aplicativo escolhido e do formato do arquivo.",
                    color = Color(0xFF8995AA), fontSize = 12.sp, modifier = Modifier.padding(vertical = 10.dp)
                )
                OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Voltar à biblioteca") }
            }
        }
    }
}
