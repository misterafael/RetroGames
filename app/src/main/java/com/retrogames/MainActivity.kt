package com.retrogames

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            RetroGamesTheme {
                RetroGamesApp()
            }
        }
    }
}

@Composable
private fun RetroGamesTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color(0xFF72E0B5),
            secondary = Color(0xFFFFC857),
            background = Color(0xFF10131C),
            surface = Color(0xFF1B2030)
        ),
        content = content
    )
}

private data class GameSystem(
    val name: String,
    val detail: String,
    val symbol: String
)

@Composable
private fun RetroGamesApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("retrogames_storage", 0) }
    var setupComplete by remember { mutableStateOf(prefs.getBoolean("setup_complete", false)) }
    var coreLocation by rememberSaveable {
        mutableStateOf(prefs.getString("core_location", "") ?: "")
    }
    var gamesLocation by rememberSaveable {
        mutableStateOf(prefs.getString("games_location", "") ?: "")
    }
    var pendingFolder by remember { mutableStateOf("") }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, flags)
            }
            if (pendingFolder == "cores") {
                coreLocation = uri.toString()
                prefs.edit().putString("core_location", coreLocation).apply()
            } else if (pendingFolder == "games") {
                gamesLocation = uri.toString()
                prefs.edit().putString("games_location", gamesLocation).apply()
            }
        }
        pendingFolder = ""
    }

    if (!setupComplete) {
        StorageSetupScreen(
            coreLocation = coreLocation,
            gamesLocation = gamesLocation,
            onUseInternalCores = {
                coreLocation = "internal"
                prefs.edit().putString("core_location", coreLocation).apply()
            },
            onChooseCoresFolder = {
                pendingFolder = "cores"
                folderPicker.launch(null)
            },
            onUseInternalGames = {
                gamesLocation = "internal"
                prefs.edit().putString("games_location", gamesLocation).apply()
            },
            onChooseGamesFolder = {
                pendingFolder = "games"
                folderPicker.launch(null)
            },
            onContinue = {
                prefs.edit()
                    .putString("core_location", coreLocation)
                    .putString("games_location", gamesLocation)
                    .putBoolean("setup_complete", true)
                    .apply()
                setupComplete = true
            }
        )
    } else {
        RetroGamesHome()
    }
}

@Composable
private fun StorageSetupScreen(
    coreLocation: String,
    gamesLocation: String,
    onUseInternalCores: () -> Unit,
    onChooseCoresFolder: () -> Unit,
    onUseInternalGames: () -> Unit,
    onChooseGamesFolder: () -> Unit,
    onContinue: () -> Unit
) {
    val ready = coreLocation.isNotBlank() && gamesLocation.isNotBlank()

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color(0xFF10131C)
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Column(modifier = Modifier.padding(top = 20.dp, bottom = 4.dp)) {
                    Text(
                        "RETROGAMES",
                        color = Color(0xFF72E0B5),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 3.sp
                    )
                    Text(
                        "Onde guardar seus arquivos?",
                        color = Color.White,
                        fontSize = 25.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 10.dp)
                    )
                    Text(
                        "Configure os arquivos do aplicativo e a biblioteca de jogos separadamente. Você poderá escolher uma pasta na memória interna ou no cartão SD.",
                        color = Color(0xFFB8C0D4),
                        fontSize = 14.sp,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
            item {
                StorageChoiceCard(
                    title = "Núcleos e configurações",
                    description = "Arquivos necessários para executar e configurar os emuladores.",
                    selected = coreLocation,
                    onInternal = onUseInternalCores,
                    onFolder = onChooseCoresFolder
                )
            }
            item {
                StorageChoiceCard(
                    title = "Pasta dos jogos",
                    description = "Local independente para suas ROMs e arquivos de jogos. Não será misturado com os núcleos nem com as configurações.",
                    selected = gamesLocation,
                    onInternal = onUseInternalGames,
                    onFolder = onChooseGamesFolder
                )
            }
            item {
                Button(
                    onClick = onContinue,
                    enabled = ready,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF72E0B5),
                        contentColor = Color(0xFF10131C),
                        disabledContainerColor = Color(0xFF39434B),
                        disabledContentColor = Color(0xFF89939B)
                    )
                ) {
                    Text("Continuar", fontWeight = FontWeight.Bold)
                }
                Text(
                    "Você precisa escolher os dois locais para continuar.",
                    color = Color(0xFF8995AA),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 8.dp, bottom = 20.dp)
                )
            }
        }
    }
}

@Composable
private fun StorageChoiceCard(
    title: String,
    description: String,
    selected: String,
    onInternal: () -> Unit,
    onFolder: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1B2030))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(
                description,
                color = Color(0xFFADB7CB),
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 6.dp, bottom = 12.dp)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onInternal,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Memória interna", fontSize = 12.sp)
                }
                Button(
                    onClick = onFolder,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Escolher pasta", fontSize = 12.sp)
                }
            }
            if (selected.isNotBlank()) {
                Text(
                    if (selected == "internal") "Local selecionado: memória interna do aplicativo"
                    else "Pasta selecionada: armazenamento escolhido",
                    color = Color(0xFF72E0B5),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 10.dp)
                )
            } else {
                Text(
                    "Nenhum local selecionado",
                    color = Color(0xFFFFC857),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 10.dp)
                )
            }
        }
    }
}

@Composable
private fun RetroGamesHome() {
    val systems = listOf(
        GameSystem("Arcade", "Clássicos de fliperama", "🕹️"),
        GameSystem("Nintendo", "Jogos clássicos de console", "🎮"),
        GameSystem("Super Nintendo", "Aventura em 16 bits", "✨"),
        GameSystem("Mega Drive", "Clássicos de 16 bits", "🚀"),
        GameSystem("Game Boy", "Portáteis clássicos", "🎒"),
        GameSystem("PlayStation", "Primeira geração", "💿")
    )

    Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF10131C)) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 18.dp, bottom = 8.dp)
                ) {
                    Text(
                        "RETROGAMES",
                        color = Color(0xFF72E0B5),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 3.sp
                    )
                    Text(
                        "Sua coleção de clássicos",
                        color = Color.White,
                        fontSize = 27.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                    Text(
                        "Uma plataforma para reunir seus jogos retrô.",
                        color = Color(0xFFB8C0D4),
                        fontSize = 14.sp,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
            }
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF263A3A))
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text("BIBLIOTECA", color = Color(0xFF72E0B5), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "Seus jogos, do seu jeito",
                            color = Color.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                        Text(
                            "Os jogos ficam em uma pasta separada dos núcleos e das configurações.",
                            color = Color(0xFFD5E2DF),
                            fontSize = 13.sp,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }
            }
            item {
                Text(
                    "SISTEMAS",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                )
            }
            items(systems) { system -> SystemCard(system) }
            item {
                Text(
                    "Estrutura inicial • versão 0.1.0",
                    color = Color(0xFF7F899F),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(vertical = 18.dp)
                )
            }
        }
    }
}

@Composable
private fun SystemCard(system: GameSystem) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1B2030))
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .background(Color(0xFF293448), RoundedCornerShape(12.dp))
                    .padding(12.dp)
            ) {
                Text(system.symbol, fontSize = 25.sp)
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 14.dp)
            ) {
                Text(system.name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(system.detail, color = Color(0xFFADB7CB), fontSize = 13.sp)
            }
            Text("›", color = Color(0xFF72E0B5), fontSize = 28.sp)
        }
    }
}
