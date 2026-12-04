package com.retrogames
import android.content.Intent
import android.net.Uri
import android.os.Bundle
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

private data class StorageCategory(val key: String, val title: String, val description: String)
private val storageCategories = listOf(
    StorageCategory("games_location", "Jogos", "ROMs e arquivos dos jogos."),
    StorageCategory("saves_location", "Saves e partidas", "Partidas salvas, estados e backups."),
    StorageCategory("core_location", "Núcleos (cores)", "Arquivos dos núcleos de emulação."),
    StorageCategory("emulators_location", "Emuladores", "Arquivos e componentes dos emuladores."),
    StorageCategory("config_location", "Configurações", "Perfis, controles e preferências.")
)
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF72E0B5), secondary = Color(0xFFFFC857), background = Color(0xFF10131C), surface = Color(0xFF1B2030))) { RetroGamesApp() } }
    }
}
@Composable
private fun RetroGamesApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("retrogames_storage", 0) }
    var setupComplete by remember { mutableStateOf(prefs.getBoolean("setup_complete", false)) }
    val locations = remember { mutableStateMapOf<String, String>().apply { storageCategories.forEach { put(it.key, prefs.getString(it.key, "") ?: "") } } }
    var pendingCategory by remember { mutableStateOf("") }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null && pendingCategory.isNotBlank()) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }
            locations[pendingCategory] = uri.toString()
            prefs.edit().putString(pendingCategory, uri.toString()).apply()
        }
        pendingCategory = ""
    }
    if (!setupComplete) {
        StorageSetupScreen(locations, onInternal = { key -> locations[key] = "internal"; prefs.edit().putString(key, "internal").apply() }, onFolder = { key -> pendingCategory = key; folderPicker.launch(null) }, onContinue = {
            val edit = prefs.edit()
            locations.forEach { (key, value) -> edit.putString(key, value) }
            edit.putBoolean("setup_complete", true).apply()
            setupComplete = true
        })
    } else RetroGamesHome()
}
@Composable
private fun StorageSetupScreen(locations: Map<String, String>, onInternal: (String) -> Unit, onFolder: (String) -> Unit, onContinue: () -> Unit) {
    val ready = storageCategories.all { !locations[it.key].isNullOrBlank() }
    Surface(Modifier.fillMaxSize(), color = Color(0xFF10131C)) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                Column(Modifier.padding(top = 18.dp, bottom = 4.dp)) {
                    Text("RETROGAMES", color = Color(0xFF72E0B5), fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                    Text("Organize seus arquivos", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))
                    Text("Escolha um destino independente para cada categoria. Você pode usar a memória interna, cartão SD ou pendrive compatível.", color = Color(0xFFB8C0D4), fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
                }
            }
            items(storageCategories, key = { it.key }) { category ->
                StorageChoiceCard(category, locations[category.key].orEmpty(), { onInternal(category.key) }, { onFolder(category.key) })
            }
            item {
                Button(onClick = onContinue, enabled = ready, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF72E0B5), contentColor = Color(0xFF10131C))) { Text("Salvar e continuar", fontWeight = FontWeight.Bold) }
                Text("Todos os cinco destinos precisam ser escolhidos. Você poderá alterá-los depois nas configurações.", color = Color(0xFF8995AA), fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp, bottom = 20.dp))
            }
        }
    }
}
@Composable
private fun StorageChoiceCard(category: StorageCategory, selected: String, onInternal: () -> Unit, onFolder: () -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF1B2030))) {
        Column(Modifier.padding(16.dp)) {
            Text(category.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(category.description, color = Color(0xFFADB7CB), fontSize = 13.sp, modifier = Modifier.padding(top = 5.dp, bottom = 12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onInternal, modifier = Modifier.weight(1f)) { Text("Memória interna", fontSize = 12.sp) }
                Button(onClick = onFolder, modifier = Modifier.weight(1f)) { Text("Escolher pasta", fontSize = 12.sp) }
            }
            Text(when { selected.isBlank() -> "Nenhum local selecionado"; selected == "internal" -> "Selecionado: memória interna do aplicativo"; else -> "Selecionado: pasta externa escolhida" }, color = if (selected.isBlank()) Color(0xFFFFC857) else Color(0xFF72E0B5), fontSize = 12.sp, modifier = Modifier.padding(top = 9.dp))
        }
    }
}
private data class GameEntry(val name: String, val location: String, val size: String)
private val supportedGameExtensions = setOf("zip","7z","rar","iso","cue","chd","nes","fds","sfc","smc","gba","gbc","gb","md","gen","bin","rom","n64","z64","v64","nds","3ds","cso","pbp")
private fun readableSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
    bytes < 1024L * 1024L * 1024L -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    else -> "%.2f GB".format(bytes / (1024.0 * 1024.0 * 1024.0))
}
private fun loadGames(context: android.content.Context): List<GameEntry> {
    val result = mutableListOf<GameEntry>()
    RetroGamesStorage.internalGamesDirectory(context)?.walkTopDown()?.filter { it.isFile && it.extension.lowercase() in supportedGameExtensions }?.forEach { result += GameEntry(it.name, "Memória interna", readableSize(it.length())) }
    RetroGamesStorage.gamesTreeUri(context)?.let { uri ->
        val root = DocumentFile.fromTreeUri(context, uri)
        fun scan(folder: DocumentFile, depth: Int) {
            if (depth > 5) return
            folder.listFiles().forEach { file ->
                if (file.isDirectory) scan(file, depth + 1)
                else if (file.name?.substringAfterLast('.', "")?.lowercase() in supportedGameExtensions) result += GameEntry(file.name ?: "Jogo", "Pasta selecionada", readableSize(file.length()))
            }
        }
        if (root != null && root.isDirectory) runCatching { scan(root, 0) }
    }
    return result.sortedBy { it.name.lowercase() }
}
@Composable
private fun RetroGamesHome() {
    val context = LocalContext.current
    var refreshToken by remember { mutableIntStateOf(0) }
    val games = remember(refreshToken) { loadGames(context) }
    Surface(Modifier.fillMaxSize(), color = Color(0xFF10131C)) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Column(Modifier.padding(top = 16.dp, bottom = 4.dp)) {
                    Text("RETROGAMES", color = Color(0xFF72E0B5), fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                    Text("Sua coleção de clássicos", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
                    Text("Biblioteca de jogos", color = Color(0xFFB8C0D4), fontSize = 14.sp, modifier = Modifier.padding(top = 5.dp))
                }
            }
            item {
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF263A3A))) {
                    Column(Modifier.padding(16.dp)) {
                        Text("ARQUIVOS ENCONTRADOS", color = Color(0xFF72E0B5), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text("\${games.size} jogo(s) na pasta escolhida", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 5.dp))
                        Text("A lista identifica arquivos de jogos. A execução dependerá da integração do emulador correspondente.", color = Color(0xFFD5E2DF), fontSize = 12.sp, modifier = Modifier.padding(top = 5.dp))
                    }
                }
            }
            item { Button(onClick = { refreshToken++ }, modifier = Modifier.fillMaxWidth()) { Text("Atualizar biblioteca") } }
            if (games.isEmpty()) {
                item {
                    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFF1B2030))) {
                        Column(Modifier.padding(18.dp)) {
                            Text("Nenhum jogo encontrado ainda", color = Color.White, fontWeight = FontWeight.Bold)
                            Text("Copie seus arquivos de jogos para a pasta escolhida e toque em Atualizar biblioteca.", color = Color(0xFFADB7CB), fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                }
            } else items(games, key = { it.location + it.name }) { game ->
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF1B2030))) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.background(Color(0xFF293448), RoundedCornerShape(10.dp)).padding(10.dp)) { Text("🎮", fontSize = 22.sp) }
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(game.name, color = Color.White, fontWeight = FontWeight.SemiBold)
                            Text("\${game.location} • \${game.size}", color = Color(0xFFADB7CB), fontSize = 12.sp)
                        }
                    }
                }
            }
            item { Text("Jogos, saves, núcleos, emuladores e configurações usam destinos separados.", color = Color(0xFF7F899F), fontSize = 12.sp, modifier = Modifier.padding(vertical = 14.dp)) }
        }
    }
}
