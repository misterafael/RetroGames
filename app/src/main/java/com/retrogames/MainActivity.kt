package com.retrogames

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            RetroGamesTheme {
                RetroGamesHome()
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
private fun RetroGamesHome() {
    val systems = listOf(
        GameSystem("Arcade", "Clássicos de fliperama", "🕹️"),
        GameSystem("Nintendo", "Jogos clássicos de console", "🎮"),
        GameSystem("Super Nintendo", "Aventura em 16 bits", "✨"),
        GameSystem("Mega Drive", "Clássicos de 16 bits", "🚀"),
        GameSystem("Game Boy", "Portáteis clássicos", "🎒"),
        GameSystem("PlayStation", "Primeira geração", "💿")
    )

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color(0xFF10131C)
    ) {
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
                        text = "RETROGAMES",
                        color = Color(0xFF72E0B5),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 3.sp
                    )
                    Text(
                        text = "Sua coleção de clássicos",
                        color = Color.White,
                        fontSize = 27.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                    Text(
                        text = "Uma plataforma para reunir seus jogos retrô.",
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
                    colors = CardDefaults.cardColors(
                        containerColor = Color(0xFF263A3A)
                    )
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
                            "A organização dos arquivos e a seleção da pasta de jogos serão configuradas na primeira inicialização.",
                            color = Color(0xFFD5E2DF),
                            fontSize = 13.sp,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }
            }

            item {
                Text(
                    text = "SISTEMAS",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                )
            }

            items(systems) { system ->
                SystemCard(system)
            }

            item {
                Text(
                    text = "Estrutura inicial • versão 0.1.0",
                    color = Color(0xFF7F899F),
                    fontSize = 12.sp,
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(vertical = 18.dp)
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
        androidx.compose.foundation.layout.Row(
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
