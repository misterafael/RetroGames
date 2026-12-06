package com.retrogames

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.Settings
import android.net.Uri
import android.provider.DocumentsContract
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.google.firebase.messaging.FirebaseMessaging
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
    private val notificationPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val topic = if (BuildConfig.UPDATE_CHANNEL == "test") "retrogames-test" else "retrogames-public"
        // A falha temporária do Firebase não pode impedir a abertura da biblioteca.\n        runCatching { FirebaseMessaging.getInstance().subscribeToTopic(topic) }
        savePendingUpdate(intent)
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Color(0xFF72E0B5), secondary = Color(0xFFFFC857),
                background = Color(0xFF10131C), surface = Color(0xFF1B2030)
            )) { RetroGamesApp() }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        savePendingUpdate(intent)
    }

    private fun savePendingUpdate(source: Intent?) {
        val action = source?.action ?: return
        if (action != "OPEN_RETROGAMES_UPDATE" && action != "START_RETROGAMES_DOWNLOAD") return
        // A notificação criada pelo próprio app usa chaves update_*; a notificação
        // automática do FCM entrega as chaves originais do campo data.
        val version = source.getStringExtra("update_version") ?: source.getStringExtra("version")
        val downloadUrl = source.getStringExtra("update_download_url") ?: source.getStringExtra("download_url")
        val releaseUrl = source.getStringExtra("update_release_url") ?: source.getStringExtra("release_url")
        if (version.isNullOrBlank() || downloadUrl.isNullOrBlank()) return
        getSharedPreferences("retrogames_updates", MODE_PRIVATE).edit()
            .putString("pending_version", version)
            .putString("pending_download_url", downloadUrl)
            .putString("pending_release_url", releaseUrl.orEmpty())
            .putBoolean("start_download_when_ready", action == "START_RETROGAMES_DOWNLOAD")
            .apply()
    }
}

@Composable
private fun RetroGamesApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("retrogames_storage", 0) }
    val updatePrefs = remember { context.getSharedPreferences("retrogames_updates", 0) }
    var pendingUpdateVersion by remember { mutableStateOf(updatePrefs.getString("pending_version", null)) }
    var pendingDownloadUrl by remember { mutableStateOf(updatePrefs.getString("pending_download_url", null)) }
    DisposableEffect(updatePrefs) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { shared, key ->
            if (key == "pending_version" || key == "pending_download_url") {
                pendingUpdateVersion = shared?.getString("pending_version", null)
                pendingDownloadUrl = shared?.getString("pending_download_url", null)
            }
        }
        updatePrefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { updatePrefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    var setupComplete by remember { mutableStateOf(prefs.getBoolean("setup_complete", false)) }
    var editingLocations by remember { mutableStateOf(false) }
    var showingEmulators by remember { mutableStateOf(false) }
    var storageError by remember { mutableStateOf<String?>(null) }
    var pendingExternalSelection by remember { mutableStateOf(false) }
    var showingExternalVolumes by remember { mutableStateOf(false) }
    var externalVolumeOptions by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var selectedLocation by remember {
        mutableStateOf(prefs.getString("games_location", "") ?: "")
    }
    LaunchedEffect(Unit) {
        if (selectedLocation == "internal") {
            val accessGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()
            if (!accessGranted || !RetroGamesStorage.initialize(context)) {
                setupComplete = false
                storageError = if (!accessGranted) {
                    "Para criar RetroGames na raiz da memória interna, permita Acesso a todos os arquivos nas configurações do Android."
                } else {
                    "Não foi possível confirmar todas as pastas na memória interna. Tente autorizar novamente."
                }
            }
        }
    }
    fun finishDirectStorage(location: String): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
            storageError = "A permissão de acesso aos arquivos não foi concedida. Ative-a para o RetroGames criar as pastas."
            return false
        }
        val previous = prefs.getString("games_location", "").orEmpty()
        selectedLocation = location
        val edit = prefs.edit()
        storageCategories.forEach { edit.putString(it.key, location) }
        edit.apply()
        if (RetroGamesStorage.initialize(context)) {
            prefs.edit().putBoolean("setup_complete", true).apply()
            setupComplete = true
            editingLocations = false
            storageError = null
            showingExternalVolumes = false
            return true
        }
        val rollback = prefs.edit()
        storageCategories.forEach { rollback.putString(it.key, previous) }
        rollback.apply()
        selectedLocation = previous
        storageError = "O Android não permitiu criar ou validar todas as pastas no armazenamento escolhido."
        return false
    }
    fun finishInternalSetup(): Boolean = finishDirectStorage("internal")
    fun finishVolumeSetup(path: String): Boolean = finishDirectStorage("volume:$path")
    fun showExternalVolumes() {
        val volumes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                val manager = context.getSystemService(StorageManager::class.java)
                manager.storageVolumes
                    .filter { it.isRemovable && it.state == Environment.MEDIA_MOUNTED }
                    .mapNotNull { volume ->
                        volume.directory?.absolutePath?.let { path ->
                            volume.getDescription(context) to path
                        }
                    }
            }.getOrDefault(emptyList())
        } else emptyList()
        externalVolumeOptions = volumes
        // Um toque no botão externo deve concluir a seleção sem abrir uma segunda tela.
        // Se houver mais de um volume removível, usa o primeiro volume montado informado pelo Android.
        val preferredVolume = volumes.firstOrNull()
        if (preferredVolume == null) {
            storageError = "Nenhum cartão SD ou dispositivo USB montado foi encontrado. Conecte o dispositivo e tente novamente."
        } else {
            finishVolumeSetup(preferredVolume.second)
        }
    }
    val storagePermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()) {
            if (pendingExternalSelection) {
                pendingExternalSelection = false
                showExternalVolumes()
            } else {
                finishInternalSetup()
            }
        } else {
            pendingExternalSelection = false
            storageError = "Permissão não concedida. Ative 'Acesso a todos os arquivos' para continuar."
        }
    }
    fun finishStorageSetup(uri: Uri, alreadyGranted: Boolean = false): Boolean {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val previous = prefs.getString("games_location", "") ?: ""
        val treeDocumentId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
        if (treeDocumentId.isNullOrBlank()) {
            storageError = "O Android não permite autorizar a raiz inteira deste armazenamento. Escolha uma pasta existente, como Documentos; o RetroGames criará RetroGames e todas as subpastas dentro dela."
            return false
        }
        val granted = if (alreadyGranted) {
            context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }
        } else runCatching {
            context.contentResolver.takePersistableUriPermission(uri, flags)
            context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }
        }.getOrDefault(false)
        if (!granted) {
            storageError = "O Android precisa autorizar a gravação na raiz do armazenamento. Confirme em 'Usar esta pasta'; não crie nenhuma pasta manualmente."
            return false
        }
        selectedLocation = uri.toString()
        val edit = prefs.edit()
        storageCategories.forEach { edit.putString(it.key, selectedLocation) }
        edit.apply()
        if (RetroGamesStorage.initialize(context)) {
            prefs.edit().putBoolean("setup_complete", true).apply()
            setupComplete = true
            editingLocations = false
            storageError = null
            return true
        }
        val rollback = prefs.edit()
        storageCategories.forEach { rollback.putString(it.key, previous) }
        rollback.apply()
        selectedLocation = previous
        storageError = "Não foi possível criar as pastas automaticamente neste dispositivo. Verifique se a raiz permite gravação e tente novamente."
        return false
    }

    fun reuseSavedStorage(isExternal: Boolean): Boolean {
        val saved = prefs.getString("games_location", "").orEmpty()
        if (saved.isBlank()) return false
        if (saved == "internal") {
            return if (!isExternal) finishInternalSetup() else false
        }
        if (saved.startsWith("volume:")) {
            return if (isExternal) finishDirectStorage(saved) else false
        }
        val uri = runCatching { Uri.parse(saved) }.getOrNull() ?: return false
        val documentId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: return false
        val isPrimary = documentId.startsWith("primary:")
        if (isPrimary == isExternal) return false
        return finishStorageSetup(uri, alreadyGranted = true)
    }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) finishStorageSetup(uri)
    }

    Box(Modifier.fillMaxSize()) {
        if (!setupComplete || editingLocations) {
            StorageSetupScreen(
                selectedLocation = selectedLocation,
                isEditing = setupComplete,
                storageError = storageError,
                onInternal = {
                    storageError = null
                    if (!reuseSavedStorage(isExternal = false)) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
                            val permissionIntent = Intent(
                                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            )
                            runCatching { storagePermissionLauncher.launch(permissionIntent) }
                                .onFailure {
                                    storagePermissionLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                                }
                        } else {
                            finishInternalSetup()
                        }
                    }
                },
                onExternal = {
                    storageError = null
                    if (!reuseSavedStorage(isExternal = true)) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            pendingExternalSelection = true
                            if (Environment.isExternalStorageManager()) {
                                pendingExternalSelection = false
                                showExternalVolumes()
                            } else {
                                val permissionIntent = Intent(
                                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                    Uri.parse("package:${context.packageName}")
                                )
                                runCatching { storagePermissionLauncher.launch(permissionIntent) }
                                    .onFailure {
                                        storagePermissionLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                                    }
                            }
                        } else {
                            folderPicker.launch(null)
                        }
                    }
                },
                onCancel = { editingLocations = false }
            )
        } else if (showingEmulators) {
            EmulatorManagerScreen(onBack = { showingEmulators = false })
        } else {
            RetroGamesHome(onOpenStorage = { editingLocations = true }, onOpenEmulators = { showingEmulators = true })
        }

        if (showingExternalVolumes) {
            AlertDialog(
                onDismissRequest = { showingExternalVolumes = false },
                title = { Text("Escolha o cartão ou USB") },
                text = {
                    Column {
                        externalVolumeOptions.forEach { (label, path) ->
                            TextButton(
                                onClick = { finishVolumeSetup(path) },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(label) }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showingExternalVolumes = false }) { Text("Cancelar") }
                }
            )
        }

        if (!pendingUpdateVersion.isNullOrBlank()) {
            RetroGamesUpdateBanner(
                version = pendingUpdateVersion.orEmpty(),
                downloadUrl = pendingDownloadUrl.orEmpty(),
                onDismiss = {
                    pendingUpdateVersion = null
                    pendingDownloadUrl = null
                    updatePrefs.edit().remove("pending_version").remove("pending_download_url").remove("pending_release_url").apply()
                }
            )
        }
    }
}

@Composable
private fun StorageSetupScreen(
    selectedLocation: String,
    isEditing: Boolean,
    onInternal: () -> Unit,
    onExternal: () -> Unit,
    onCancel: () -> Unit,
    storageError: String?
) {
    val ready = selectedLocation.isNotBlank()
    Surface(Modifier.fillMaxSize(), color = Color(0xFF10131C)) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("RETROGAMES", color = Color(0xFF72E0B5), fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
            Text(if (isEditing) "Alterar armazenamento" else "Onde deseja guardar seus arquivos?", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 14.dp))
            Text("Escolha a memória interna ou um cartão SD/USB conectado. Depois de autorizar 'Acesso a todos os arquivos' nas configurações do Android, o RetroGames cria automaticamente a pasta RetroGames na raiz do dispositivo escolhido e, dentro dela, Jogos, Saves, Emuladores, Núcleos, Configurações e Arquivos auxiliares. Não crie nenhuma pasta manualmente.", color = Color(0xFFB8C0D4), fontSize = 14.sp, modifier = Modifier.padding(top = 12.dp, bottom = 22.dp))
            Button(onClick = onInternal, modifier = Modifier.fillMaxWidth()) { Text("Memória interna compartilhada") }
            OutlinedButton(onClick = onExternal, modifier = Modifier.fillMaxWidth()) { Text("Cartão SD ou USB / pendrive") }
            Text(when { selectedLocation == "internal" -> "Local escolhido: memória interna"; selectedLocation.isNotBlank() -> "Local externo escolhido"; else -> "Escolha onde criar as pastas" }, color = if (ready) Color(0xFF72E0B5) else Color(0xFFFFC857), fontSize = 13.sp, modifier = Modifier.padding(top = 14.dp, bottom = 18.dp))
            Text("As pastas serão criadas no local escolhido após a autorização do Android. Elas ficarão visíveis no gerenciador de arquivos.", color = Color(0xFFB8C0D4), fontSize = 12.sp)
            if (!storageError.isNullOrBlank()) {
                Text(storageError, color = Color(0xFFFF8A80), fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
            }
            if (isEditing) TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Cancelar") }
        }
    }
}

private data class GameEntry(val name: String, val location: String, val size: String, val system: String, val uri: Uri)
private val supportedGameExtensions = setOf("zip", "7z", "rar", "iso", "cue", "chd", "nes", "fds", "sfc", "smc",
    "gba", "gbc", "gb", "md", "gen", "bin", "rom", "n64", "z64", "v64", "nds", "3ds", "cso", "pbp")

private fun systemForExtension(extension: String): String = when (extension.lowercase()) {
    "nes", "fds" -> "Nintendo / NES"
    "sfc", "smc" -> "Super Nintendo"
    "gb", "gbc" -> "Game Boy"
    "gba" -> "Game Boy Advance"
    "md", "gen" -> "Mega Drive"
    "n64", "z64", "v64" -> "Nintendo 64"
    "nds" -> "Nintendo DS"
    "3ds" -> "Nintendo 3DS"
    "iso", "cue", "chd", "cso", "pbp" -> "PlayStation e discos"
    "zip", "7z", "rar" -> "Arquivo compactado — identificar conteúdo"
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
private fun RetroGamesHome(onOpenStorage: () -> Unit, onOpenEmulators: () -> Unit) {
    val context = LocalContext.current
    var refreshToken by remember { mutableStateOf(0) }
    var backupRunning by remember { mutableStateOf(false) }
    var backupStatus by remember { mutableStateOf("Nenhum backup criado nesta sessão.") }
    val scope = rememberCoroutineScope()
    var importStatus by remember { mutableStateOf("Adicione jogos; todos serão copiados diretamente para a pasta Jogos.") }
    var importing by remember { mutableStateOf(false) }
    var importingFolder by remember { mutableStateOf(false) }
    var importingSaves by remember { mutableStateOf(false) }
    var saveImportStatus by remember { mutableStateOf("Você pode trazer para cá partidas exportadas pelos emuladores.") }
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
    val savePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            importingSaves = true
            scope.launch {
                val result = withContext(Dispatchers.IO) { uris.mapNotNull { RetroGamesStorage.importSave(context, it) } }
                importingSaves = false
                saveImportStatus = "${result.size} partida(s) importada(s) para RetroGames/Saves. Formatos não reconhecidos foram ignorados."
                refreshToken++
            }
        }
    }
    val games = remember(refreshToken) { loadGames(context) }
    val saves = remember(refreshToken) { RetroGamesStorage.listFiles(context, "saves_location").filter { it.name.substringAfterLast(".", "").lowercase() in saveExtensions } }
    val saveCount = saves.size
    val auxiliaryCount = remember(refreshToken) { countFiles(context, "auxiliary_location", auxiliaryExtensions) }
    val groupedGames = games.groupBy { it.system }.toList()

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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StorageSummaryCard("Saves encontrados", saveCount, Modifier.weight(1f))
                    StorageSummaryCard("Arquivos auxiliares", auxiliaryCount, Modifier.weight(1f))
                }
            }
            item {
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1B2030))) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("GERENCIAMENTO DE PARTIDAS", color = Color(0xFF72E0B5), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text("$saveCount arquivo(s) de save encontrados", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text("As partidas ficam centralizadas em RetroGames/Saves, no dispositivo escolhido. Importe aqui saves exportados pelo emulador; os arquivos originais não serão apagados.", color = Color(0xFFADB7CB), fontSize = 12.sp)
                        OutlinedButton(
                            onClick = { savePicker.launch(arrayOf("*/*")) },
                            enabled = !importingSaves,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(if (importingSaves) "Importando partidas..." else "Importar partidas do emulador") }
                        Text(saveImportStatus, color = Color(0xFFADB7CB), fontSize = 12.sp)
                        if (saves.isNotEmpty()) {
                            Text("PARTIDAS DISPONÍVEIS", color = Color(0xFF72E0B5), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            saves.take(20).forEach { save ->
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Column(Modifier.weight(1f)) {
                                        Text(save.name, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        Text("${save.source} • ${readableSize(save.sizeBytes)}", color = Color(0xFFADB7CB), fontSize = 10.sp)
                                    }
                                    TextButton(onClick = { openSaveFile(context, save) }) { Text("Enviar") }
                                }
                            }
                            if (saves.size > 20) Text("Mostrando as primeiras 20 partidas.", color = Color(0xFFADB7CB), fontSize = 11.sp)
                        }
                        Text("A transferência depende de o emulador aceitar esse formato pelo Android. Para gravação automática diretamente nesta pasta, o próprio emulador precisa permitir escolher o diretório de saves; nem todos oferecem essa integração.", color = Color(0xFFFFC857), fontSize = 11.sp)
                        Button(
                            onClick = {
                                backupRunning = true
                                backupStatus = "Criando cópia de segurança..."
                                scope.launch {
                                    val copied = withContext(Dispatchers.IO) {
                                        runCatching { RetroGamesStorage.createSavesBackup(context) }.getOrDefault(-1)
                                    }
                                    backupRunning = false
                                    backupStatus = if (copied >= 0) "$copied arquivo(s) copiado(s) para Backups." else "Não foi possível concluir o backup. Verifique a permissão da pasta escolhida."
                                    refreshToken++
                                }
                            },
                            enabled = saveCount > 0 && !backupRunning,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(if (backupRunning) "Criando backup..." else "Criar backup agora") }
                        Text(backupStatus, color = Color(0xFFADB7CB), fontSize = 12.sp)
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
                                    OutlinedButton(onClick = {
                                        EmulatorManager.openGame(context, game.uri, game.name, game.system)
                                    }) { Text("Abrir") }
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
