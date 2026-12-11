# Lira-smart-
Lira smart 

package br.com.lirasmart

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Fundo = Color(0xFF080D14)
private val Painel = Color(0xFF121D2A)
private val Azul = Color(0xFF20B8F2)
private val Texto = Color(0xFFDCE7EF)

class MainActivity : ComponentActivity() {

    private fun abrirApp(pacote: String, endereco: String) {
        val intent = packageManager.getLaunchIntentForPackage(pacote)
        if (intent != null) {
            startActivity(intent)
        } else {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(endereco)))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            var cor by remember { mutableStateOf("Cinza") }

            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = Fundo,
                    surface = Painel,
                    primary = Azul
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Fundo)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        "LIRA SMART",
                        color = Azul,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Black
                    )

                    Text(
                        "PAINEL AUTOMOTIVO",
                        color = Texto
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        mostrador("VELOCIDADE", "--", "km/h")
                        mostrador("RPM", "--", "OBD2")
                        mostrador("BATERIA", "--", "V")
                    }

                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = Painel
                        ),
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                "TOYOTA YARIS XS 2021/2022",
                                color = Texto
                            )

                            Text("🚘", fontSize = 75.sp)

                            Text(
                                "COR: $cor",
                                color = Azul
                            )
                        }
                    }

                    Text(
                        "ACESSO RÁPIDO",
                        color = Azul,
                        fontWeight = FontWeight.Bold
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        atalho("Waze", Modifier.weight(1f)) {
                            abrirApp(
                                "com.waze",
                                "https://www.waze.com/"
                            )
                        }

                        atalho("Maps", Modifier.weight(1f)) {
                            abrirApp(
                                "com.google.android.apps.maps",
                                "https://maps.google.com/"
                            )
                        }

                        atalho("Spotify", Modifier.weight(1f)) {
                            abrirApp(
                                "com.spotify.music",
                                "https://open.spotify.com/"
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        atalho("YouTube Music", Modifier.weight(1f)) {
                            abrirApp(
                                "com.google.android.apps.youtube.music",
                                "https://music.youtube.com/"
                            )
                        }

                        atalho("Telefone", Modifier.weight(1f)) {
                            startActivity(
                                Intent(Intent.ACTION_DIAL)
                            )
                        }

                        atalho("Bluetooth", Modifier.weight(1f)) {
                            startActivity(
                                Intent(
                                    android.provider.Settings
                                        .ACTION_BLUETOOTH_SETTINGS
                                )
                            )
                        }
                    }

                    Text("ESCOLHA A COR DO VEÍCULO", color = Azul)

                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        listOf(
                            "Cinza", "Preto", "Branco",
                            "Prata", "Vermelho"
                        ).forEach {
                            FilterChip(
                                selected = cor == it,
                                onClick = { cor = it },
                                label = { Text(it) }
                            )
                        }
                    }

                    Spacer(Modifier.weight(1f))

                    Text(
                        "LIRA SMART • VERSÃO INICIAL",
                        color = Texto.copy(alpha = 0.5f),
                        fontSize = 10.sp
                    )
                }
            }
        }
    }
}

@Composable
fun mostrador(titulo: String, valor: String, unidade: String) {
    Card(
        modifier = Modifier.widthIn(min = 90.dp).weight(1f),
        colors = CardDefaults.cardColors(
            containerColor = Painel
        ),
        shape = RoundedCornerShape(15.dp)
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(titulo, color = Azul, fontSize = 9.sp)
            Text(
                valor,
                color = Texto,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold
            )
            Text(unidade, color = Texto, fontSize = 9.sp)
        }
    }
}

@Composable
fun atalho(
    nome: String,
    modifier: Modifier = Modifier,
    acao: () -> Unit
) {
    Button(
        onClick = acao,
        modifier = modifier.height(58.dp),
        shape = RoundedCornerShape(12.dp),
        contentPadding = PaddingValues(4.dp)
    ) {
        Text(nome, fontSize = 10.sp)
    }
}
