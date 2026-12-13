package dev.ohlaugh.sonda

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.ohlaugh.sonda.ble.BleScreen
import dev.ohlaugh.sonda.device.DeviceScreen
import dev.ohlaugh.sonda.nfc.NfcScreen
import dev.ohlaugh.sonda.ui.Amber
import dev.ohlaugh.sonda.ui.Bg
import dev.ohlaugh.sonda.ui.Muted
import dev.ohlaugh.sonda.ui.Panel
import dev.ohlaugh.sonda.ui.SondaTheme
import dev.ohlaugh.sonda.wifi.WifiScreen

/** Lista modułów. Nowy moduł = nowy wpis tutaj + gałąź w `when` w ScreenContent. */
enum class Screen(val title: String, val icon: String, val description: String) {
    Home("SONDA", "", ""),
    Nfc("NFC", "📡", "tagi, karty, surowe komendy"),
    Ble("BLUETOOTH", "🔵", "co nadaje wokół ciebie"),
    Wifi("WI-FI", "📶", "sieci, kanały, szyfrowanie"),
    Device("TELEFON", "🩺", "sprzęt, czujniki, Linux pod spodem"),
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { SondaTheme { SondaApp() } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SondaApp() {
    var screen by rememberSaveable { mutableStateOf(Screen.Home) }
    BackHandler(enabled = screen != Screen.Home) { screen = Screen.Home }

    Scaffold(
        containerColor = Bg,
        topBar = {
            TopAppBar(
                title = { Text(screen.title, color = Amber, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    if (screen != Screen.Home) TextButton(onClick = { screen = Screen.Home }) { Text("←", color = Amber) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Bg),
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (screen) {
                Screen.Home -> HomeScreen { screen = it }
                Screen.Nfc -> NfcScreen()
                Screen.Ble -> BleScreen()
                Screen.Wifi -> WifiScreen()
                Screen.Device -> DeviceScreen()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(onOpen: (Screen) -> Unit) {
    Column(Modifier.padding(16.dp)) {
        Card(colors = CardDefaults.cardColors(containerColor = Amber), modifier = Modifier.fillMaxWidth()) {
            Text(
                " /\\_/\\\n( o.o )  Cześć! Wybierz moduł.\n > ^ <",
                color = Color(0xFF1A1006), fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(14.dp),
            )
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            contentPadding = PaddingValues(vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(Screen.entries.filter { it != Screen.Home }) { s ->
                Card(
                    onClick = { onOpen(s) },
                    colors = CardDefaults.cardColors(containerColor = Panel),
                    modifier = Modifier.heightIn(min = 100.dp),
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(s.icon, style = MaterialTheme.typography.titleLarge)
                        Text(s.title, color = Amber, fontWeight = FontWeight.Bold)
                        Text(s.description, color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        Text(
            "Używaj tylko na swoich urządzeniach, kartach i sieciach albo za zgodą właściciela.",
            color = Muted, style = MaterialTheme.typography.bodySmall,
        )
    }
}
