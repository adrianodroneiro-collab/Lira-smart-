package com.lirasmart.app

import android.Manifest
import android.app.UiModeManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.provider.Settings
import android.os.Build
import android.os.Bundle
import android.support.v4.media.MediaBrowserCompat
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaControllerCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.lirasmart.app.media.LocalMusicService
import com.lirasmart.app.obd.ObdReader
import com.lirasmart.app.obd.VehicleReadings
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

private val Graphite = Color(0xFF111820)
private val Panel = Color(0xFF1B2631)
private val PanelLight = Color(0xFF263440)
private val SeaBlue = Color(0xFF9ADCEB)
private val MainText = Color(0xFFE7EEF2)
private val MutedText = Color(0xFF9BAAB5)

private data class AppShortcut(val title: String, val packageName: String)

class MainActivity : ComponentActivity() {
    private var bluetoothStatus by mutableStateOf("Verificando")
    private var carModeStatus by mutableStateOf("Verificando")
    private var songTitle by mutableStateOf("Nenhuma faixa em reprodução")
    private var songArtist by mutableStateOf("Sua biblioteca local aparece no Android Auto")
    private var isPlaying by mutableStateOf(false)
    private var localTrackCount by mutableIntStateOf(0)
    private var hasLibraryPermission by mutableStateOf(false)
    private var obdStatus by mutableStateOf("Adaptador não conectado")
    private var vehicleReadings by mutableStateOf(VehicleReadings())
    private var pairedObdDevices by mutableStateOf<List<BluetoothDevice>?>(null)
    private var installedShortcuts by mutableStateOf(emptyList<AppShortcut>())
    private var pendingObdPicker = false
    private var obdReader: ObdReader? = null
    private var mediaController: MediaControllerCompat? = null
    private var mediaBrowser: MediaBrowserCompat? = null

    private val controllerCallback = object : MediaControllerCompat.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadataCompat?) {
            songTitle = metadata?.getString(MediaMetadataCompat.METADATA_KEY_TITLE)
                ?: "Nenhuma faixa em reprodução"
            songArtist = metadata?.getString(MediaMetadataCompat.METADATA_KEY_ARTIST)
                ?: "Sua biblioteca local aparece no Android Auto"
        }

        override fun onPlaybackStateChanged(state: PlaybackStateCompat?) {
            isPlaying = state?.state == PlaybackStateCompat.STATE_PLAYING
        }
    }

    private val allSongsSubscription = object : MediaBrowserCompat.SubscriptionCallback() {
        override fun onChildrenLoaded(
            parentId: String,
            children: MutableList<MediaBrowserCompat.MediaItem>
        ) {
            localTrackCount = children.size
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        connectMediaBrowser()
        refreshConnectionStates()
        installedShortcuts = listOf(
            AppShortcut("Waze", "com.waze"),
            AppShortcut("Maps", "com.google.android.apps.maps"),
            AppShortcut("Spotify", "com.spotify.music"),
            AppShortcut("YouTube Music", "com.google.android.apps.youtube.music"),
            AppShortcut("Android Auto", "com.google.android.projection.gearhead")
        ).filter { packageManager.getLaunchIntentForPackage(it.packageName) != null }
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = SeaBlue, background = Graphite, surface = Panel)) {
                Surface(modifier = Modifier.fillMaxSize(), color = Graphite) {
                    LiraDashboard(
                        bluetoothStatus = bluetoothStatus,
                        carModeStatus = carModeStatus,
                        songTitle = songTitle,
                        songArtist = songArtist,
                        isPlaying = isPlaying,
                        localTrackCount = localTrackCount,
                        hasLibraryPermission = hasLibraryPermission,
                        obdStatus = obdStatus,
                        vehicleReadings = vehicleReadings,
                        pairedObdDevices = pairedObdDevices,
                        installedShortcuts = installedShortcuts,
                        onRefresh = ::refreshConnectionStates,
                        onRequestBluetooth = ::requestBluetoothPermission,
                        onChooseObd = ::chooseObdAdapter,
                        onObdDeviceSelected = ::connectObdAdapter,
                        onObdDialogDismiss = { pairedObdDevices = null },
                        onOpenBluetoothSettings = {
                            startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                            pairedObdDevices = null
                        },
                        onLaunchApp = ::launchApp,
                        onDial = { startActivity(Intent(Intent.ACTION_DIAL)) },
                        onOpenBluetoothSettingsShortcut = {
                            startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                        },
                        onRequestAudio = ::requestAudioPermission,
                        onPlayPause = {
                            mediaController?.transportControls?.let { controls ->
                                if (isPlaying) controls.pause() else controls.play()
                            }
                        },
                        onPrevious = { mediaController?.transportControls?.skipToPrevious() },
                        onNext = { mediaController?.transportControls?.skipToNext() }
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        obdReader?.close()
        mediaController?.unregisterCallback(controllerCallback)
        mediaBrowser?.disconnect()
        super.onDestroy()
    }

    private fun connectMediaBrowser() {
        mediaBrowser = MediaBrowserCompat(
            this,
            ComponentName(this, LocalMusicService::class.java),
            object : MediaBrowserCompat.ConnectionCallback() {
                override fun onConnected() {
                    val browser = mediaBrowser ?: return
                    val controller = MediaControllerCompat(this@MainActivity, browser.sessionToken)
                    mediaController = controller
                    controller.registerCallback(controllerCallback)
                    MediaControllerCompat.setMediaController(this@MainActivity, controller)
                    val metadata = controller.metadata
                    controllerCallback.onMetadataChanged(metadata)
                    controllerCallback.onPlaybackStateChanged(controller.playbackState)
                    subscribeToLocalLibrary()
                }

                override fun onConnectionFailed() {
                    songArtist = "Serviço de música indisponível neste momento"
                }
            },
            null
        ).also { it.connect() }
    }

    private fun subscribeToLocalLibrary() {
        if (!hasAudioPermission()) {
            localTrackCount = 0
            return
        }
        mediaBrowser?.subscribe("all_songs", allSongsSubscription)
    }

    private fun hasAudioPermission(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        val granted = ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
        hasLibraryPermission = granted
        return granted
    }

    private fun requestAudioPermission() {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        requestPermission.launch(permission)
    }

    private val requestPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
                hasLibraryPermission = true
            subscribeToLocalLibrary()
            startService(
                android.content.Intent(this, LocalMusicService::class.java)
                    .setAction(LocalMusicService.ACTION_REFRESH_LIBRARY)
            )
        } else {
            hasLibraryPermission = false
            localTrackCount = 0
        }
    }

    private fun requestBluetoothPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            pendingObdPicker = true
            requestBluetooth.launch(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            chooseObdAdapter()
        }
    }

    private val requestBluetooth = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        refreshConnectionStates()
        if (granted && pendingObdPicker) chooseObdAdapter()
        pendingObdPicker = false
    }

    private fun chooseObdAdapter() {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestBluetoothPermission()
            return
        }
        pairedObdDevices = try {
            getSystemService(android.bluetooth.BluetoothManager::class.java)
                ?.adapter
                ?.bondedDevices
                ?.toList()
                .orEmpty()
        } catch (_: SecurityException) {
            emptyList()
        }
    }

    private fun connectObdAdapter(device: BluetoothDevice) {
        obdReader?.close()
        obdStatus = "Conectando ao adaptador OBD-II"
        vehicleReadings = VehicleReadings()
        pairedObdDevices = null
        obdReader = ObdReader(
            onStatus = { status -> runOnUiThread { obdStatus = status } },
            onReadings = { readings -> runOnUiThread { vehicleReadings = readings } }
        ).also { it.connect(device) }
    }

    private fun launchApp(packageName: String) {
        packageManager.getLaunchIntentForPackage(packageName)?.let(::startActivity)
    }

    private fun refreshConnectionStates() {
        val hasBluetoothPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        bluetoothStatus = when {
            !hasBluetoothPermission -> "Permissão necessária"
            obdStatus.startsWith("OBD-II conectado") -> "Conectado ao adaptador OBD-II"
            else -> readBluetoothStatus()
        }
        val uiModeManager = getSystemService(Context.UI_MODE_SERVICE) as UiModeManager
        carModeStatus = if (uiModeManager.currentModeType == Configuration.UI_MODE_TYPE_CAR) {
            "Modo carro ativo"
        } else {
            "Aguardando modo carro"
        }
    }

    @Suppress("DEPRECATION")
    private fun readBluetoothStatus(): String {
        val adapter = getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter
            ?: BluetoothAdapter.getDefaultAdapter()
            ?: return "Bluetooth indisponível"
        return try {
            when {
                !adapter.isEnabled -> "Desativado"
                adapter.getProfileConnectionState(BluetoothProfile.A2DP) == BluetoothProfile.STATE_CONNECTED ||
                    adapter.getProfileConnectionState(BluetoothProfile.HEADSET) == BluetoothProfile.STATE_CONNECTED ->
                    "Dispositivo conectado"
                else -> "Nenhum dispositivo conectado"
            }
        } catch (_: SecurityException) {
            "Permissão necessária"
        }
    }
}

@Composable
private fun LiraDashboard(
    bluetoothStatus: String,
    carModeStatus: String,
    songTitle: String,
    songArtist: String,
    isPlaying: Boolean,
    localTrackCount: Int,
    hasLibraryPermission: Boolean,
    obdStatus: String,
    vehicleReadings: VehicleReadings,
    pairedObdDevices: List<BluetoothDevice>?,
    installedShortcuts: List<AppShortcut>,
    onRefresh: () -> Unit,
    onRequestBluetooth: () -> Unit,
    onChooseObd: () -> Unit,
    onObdDeviceSelected: (BluetoothDevice) -> Unit,
    onObdDialogDismiss: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    onLaunchApp: (String) -> Unit,
    onDial: () -> Unit,
    onOpenBluetoothSettingsShortcut: () -> Unit,
    onRequestAudio: () -> Unit,
    onPlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit
) {
    val now by produceState(initialValue = LocalDateTime.now()) {
        while (true) {
            value = LocalDateTime.now()
            delay(1_000)
        }
    }
    val dateFormatter = remember {
        DateTimeFormatter.ofPattern("EEEE, d 'de' MMMM", Locale("pt", "BR"))
    }
    LaunchedEffect(Unit) {
        while (true) {
            onRefresh()
            delay(5_000)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
        if (maxWidth > maxHeight) {
            LandscapeDashboard(
                now = now,
                dateFormatter = dateFormatter,
                bluetoothStatus = bluetoothStatus,
                carModeStatus = carModeStatus,
                songTitle = songTitle,
                songArtist = songArtist,
                isPlaying = isPlaying,
                localTrackCount = localTrackCount,
                hasLibraryPermission = hasLibraryPermission,
                obdStatus = obdStatus,
                vehicleReadings = vehicleReadings,
                installedShortcuts = installedShortcuts,
                onRequestBluetooth = onRequestBluetooth,
                onChooseObd = onChooseObd,
                onRequestAudio = onRequestAudio,
                onPlayPause = onPlayPause,
                onPrevious = onPrevious,
                onNext = onNext,
                onLaunchApp = onLaunchApp,
                onDial = onDial,
                onOpenBluetoothSettingsShortcut = onOpenBluetoothSettingsShortcut
            )
        } else {
            PortraitDashboard(
                now = now,
                dateFormatter = dateFormatter,
                bluetoothStatus = bluetoothStatus,
                carModeStatus = carModeStatus,
                songTitle = songTitle,
                songArtist = songArtist,
                isPlaying = isPlaying,
                localTrackCount = localTrackCount,
                hasLibraryPermission = hasLibraryPermission,
                obdStatus = obdStatus,
                vehicleReadings = vehicleReadings,
                installedShortcuts = installedShortcuts,
                onRequestBluetooth = onRequestBluetooth,
                onChooseObd = onChooseObd,
                onRequestAudio = onRequestAudio,
                onPlayPause = onPlayPause,
                onPrevious = onPrevious,
                onNext = onNext,
                onLaunchApp = onLaunchApp,
                onDial = onDial,
                onOpenBluetoothSettingsShortcut = onOpenBluetoothSettingsShortcut
            )
        }
    }
    pairedObdDevices?.let { devices ->
        AlertDialog(
            onDismissRequest = onObdDialogDismiss,
            title = { Text("Adaptador OBD-II pareado") },
            text = {
                if (devices.isEmpty()) {
                    Text("Nenhum dispositivo pareado. Pare o adaptador nas configurações de Bluetooth do Android e tente novamente.")
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        devices.forEach { device ->
                            TextButton(onClick = { onObdDeviceSelected(device) }) {
                                Text("${device.name ?: "Dispositivo Bluetooth"} · ${device.address}")
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onOpenBluetoothSettings) { Text("Configurar Bluetooth") }
            },
            dismissButton = {
                TextButton(onClick = onObdDialogDismiss) { Text("Fechar") }
            }
        )
    }
}

@Composable
private fun PortraitDashboard(
    now: LocalDateTime,
    dateFormatter: DateTimeFormatter,
    bluetoothStatus: String,
    carModeStatus: String,
    songTitle: String,
    songArtist: String,
    isPlaying: Boolean,
    localTrackCount: Int,
    hasLibraryPermission: Boolean,
    obdStatus: String,
    vehicleReadings: VehicleReadings,
    installedShortcuts: List<AppShortcut>,
    onRequestBluetooth: () -> Unit,
    onChooseObd: () -> Unit,
    onRequestAudio: () -> Unit,
    onPlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onLaunchApp: (String) -> Unit,
    onDial: () -> Unit,
    onOpenBluetoothSettingsShortcut: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF556270), Graphite)))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 26.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column {
                Text(
                    "LIRA SMART",
                    color = SeaBlue,
                    fontSize = 25.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 2.sp
                )
                Text("PAINEL DO VEÍCULO", color = MutedText, fontSize = 11.sp, letterSpacing = 1.5.sp)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    now.format(DateTimeFormatter.ofPattern("HH:mm")),
                    color = MainText,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Light
                )
                Text(now.format(dateFormatter), color = MutedText, fontSize = 12.sp)
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ConnectionCard(
                title = "BLUETOOTH",
                status = bluetoothStatus,
                subtitle = if (bluetoothStatus == "Permissão necessária") "Toque para permitir o estado real" else "Estado do dispositivo",
                action = if (bluetoothStatus == "Permissão necessária") onRequestBluetooth else null,
                modifier = Modifier.weight(1f)
            )
            ConnectionCard(
                title = "ANDROID AUTO",
                status = carModeStatus,
                subtitle = "O Android não expõe a sessão do Auto a apps de mídia",
                action = null,
                modifier = Modifier.weight(1f)
            )
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = Panel)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text("VEÍCULO", color = SeaBlue, fontSize = 11.sp, letterSpacing = 1.5.sp)
                Text(
                    "Toyota Yaris XS Hatch",
                    color = MainText,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text("2021 / 2022  •  Cinza perolizado", color = MutedText, fontSize = 13.sp)
                HatchbackIllustration(
                    Modifier
                        .fillMaxWidth()
                        .height(126.dp)
                        .padding(top = 8.dp)
                )
                Text(
                    "Ilustração vetorial do veículo selecionado",
                    color = MutedText.copy(alpha = 0.72f),
                    fontSize = 10.sp
                )
            }
        }

        SensorPanel(
            obdStatus = obdStatus,
            readings = vehicleReadings,
            onChooseObd = onChooseObd,
            modifier = Modifier.fillMaxWidth()
        )

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = Panel)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("MÚSICA", color = SeaBlue, fontSize = 11.sp, letterSpacing = 1.5.sp)
                    Text(
                        if (localTrackCount > 0) "$localTrackCount faixas locais" else "Biblioteca local",
                        color = MutedText,
                        fontSize = 11.sp
                    )
                }
                Text(
                    songTitle,
                    color = MainText,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(songArtist, color = MutedText, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PlaybackButton("‹‹", onPrevious, description = "Faixa anterior")
                    PlaybackButton(
                        if (isPlaying) "Ⅱ" else "▶",
                        onPlayPause,
                        description = if (isPlaying) "Pausar" else "Reproduzir",
                        prominent = true
                    )
                    PlaybackButton("››", onNext, description = "Próxima faixa")
                }
                if (!hasLibraryPermission) {
                    OutlinedButton(
                        onClick = onRequestAudio,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Permitir acesso à biblioteca de músicas")
                    }
                }
                Text(
                    "Controles do player local. No Android Auto, a biblioteca é navegada pelo sistema do carro.",
                    color = MutedText.copy(alpha = 0.8f),
                    fontSize = 11.sp
                )
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun LandscapeDashboard(
    now: LocalDateTime,
    dateFormatter: DateTimeFormatter,
    bluetoothStatus: String,
    carModeStatus: String,
    songTitle: String,
    songArtist: String,
    isPlaying: Boolean,
    localTrackCount: Int,
    hasLibraryPermission: Boolean,
    obdStatus: String,
    vehicleReadings: VehicleReadings,
    onRequestBluetooth: () -> Unit,
    onChooseObd: () -> Unit,
    onRequestAudio: () -> Unit,
    onPlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    installedShortcuts: List<AppShortcut>,
    onLaunchApp: (String) -> Unit,
    onDial: () -> Unit,
    onOpenBluetoothSettingsShortcut: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF637183), Color(0xFF283441), Graphite)))
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text("LIRA SMART", color = SeaBlue, fontSize = 23.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                Text("PAINEL DO VEÍCULO", color = MutedText, fontSize = 10.sp, letterSpacing = 1.4.sp)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(now.format(DateTimeFormatter.ofPattern("HH:mm")), color = MainText, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                Text(now.format(dateFormatter), color = MainText.copy(alpha = 0.8f), fontSize = 12.sp)
            }
            Text("EDIÇÃO YARIS XS", color = SeaBlue, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Card(
                modifier = Modifier.weight(0.82f).fillMaxSize(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = Panel.copy(alpha = 0.96f))
            ) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(18.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("VELOCIDADE", color = MainText, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Column {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                vehicleReadings.speedKmh?.toString() ?: "—",
                                color = MainText,
                                fontSize = 46.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(" km/h", color = SeaBlue, fontSize = 15.sp, modifier = Modifier.padding(bottom = 8.dp))
                        }
                        Text(
                            if (vehicleReadings.speedKmh == null) obdStatus else "Leitura OBD-II",
                            color = MutedText,
                            fontSize = 12.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        if (vehicleReadings.speedKmh == null) "Sem leitura do adaptador" else "Dados do veículo",
                        color = MutedText.copy(alpha = 0.75f),
                        fontSize = 10.sp
                    )
                }
            }

            Card(
                modifier = Modifier.weight(1.55f).fillMaxSize(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF17212B))
            ) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text("TOYOTA YARIS XS HATCH", color = MainText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text("2021 / 2022  •  CINZA PEROLIZADO", color = SeaBlue, fontSize = 10.sp, letterSpacing = 0.8.sp)
                    HatchbackIllustration(
                        Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(top = 4.dp)
                    )
                    Text("Ilustração vetorial", color = MutedText.copy(alpha = 0.72f), fontSize = 9.sp)
                }
            }

            Column(
                modifier = Modifier.weight(0.95f).fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ConnectionCard(
                    title = "BLUETOOTH",
                    status = bluetoothStatus,
                    subtitle = "Estado reportado pelo dispositivo",
                    action = if (bluetoothStatus == "Permissão necessária") onRequestBluetooth else null,
                    modifier = Modifier.weight(1f)
                )
                ConnectionCard(
                    title = "ANDROID AUTO",
                    status = carModeStatus,
                    subtitle = "Sessão do Android Auto não exposta pelo SDK de mídia",
                    action = null,
                    modifier = Modifier.weight(1f)
                )
                SensorPanel(
                    obdStatus = obdStatus,
                    readings = vehicleReadings,
                    onChooseObd = onChooseObd,
                    modifier = Modifier.weight(1.7f)
                )
            }
        }

        QuickLaunchBar(installedShortcuts, onLaunchApp, onDial, onOpenBluetoothSettingsShortcut)

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = Panel.copy(alpha = 0.98f))
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("♫", color = SeaBlue, fontSize = 32.sp)
                Column(modifier = Modifier.weight(1f)) {
                    Text("CENTRAL DE MÚSICA", color = SeaBlue, fontSize = 10.sp, letterSpacing = 1.sp)
                    Text(songTitle, color = MainText, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (localTrackCount > 0) songArtist else if (hasLibraryPermission) "Nenhuma faixa local encontrada" else "Biblioteca local sem permissão",
                        color = MutedText,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!hasLibraryPermission) {
                    OutlinedButton(onClick = onRequestAudio) { Text("Biblioteca") }
                }
                PlaybackButton("‹‹", onPrevious, "Faixa anterior")
                PlaybackButton(if (isPlaying) "Ⅱ" else "▶", onPlayPause, "Reproduzir ou pausar", prominent = true)
                PlaybackButton("››", onNext, "Próxima faixa")
            }
        }
    }
}

@Composable
private fun ConnectionCard(
    title: String,
    status: String,
    subtitle: String,
    action: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val card: @Composable () -> Unit = {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = PanelLight)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(title, color = SeaBlue, fontSize = 10.sp, letterSpacing = 1.sp)
                Text(status, color = MainText, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text(subtitle, color = MutedText, fontSize = 10.sp, lineHeight = 14.sp)
            }
        }
    }
    Box(modifier = modifier) {
        if (action == null) {
            card()
        } else {
            Box(modifier = Modifier.fillMaxWidth().clickable(onClick = action)) { card() }
        }
    }
}

@Composable
private fun SensorPanel(
    obdStatus: String,
    readings: VehicleReadings,
    onChooseObd: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = PanelLight)
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("SENSORES OBD-II", color = SeaBlue, fontSize = 10.sp, letterSpacing = 1.sp)
            Text(
                obdStatus,
                color = MainText,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                SensorValue("Velocidade", readings.speedKmh?.let { "$it km/h" } ?: "—")
                SensorValue("RPM", readings.rpm?.toString() ?: "—")
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                SensorValue("Líquido", readings.coolantTemperatureC?.let { "$it °C" } ?: "—")
                SensorValue(
                    "Tensão ECU",
                    readings.controlModuleVoltage?.let { String.format(Locale.US, "%.1f V", it) } ?: "—"
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                SensorValue("Ambiente", readings.ambientTemperatureC?.let { "$it °C" } ?: "—")
                SensorValue("Óleo", readings.engineOilTemperatureC?.let { "$it °C" } ?: "—")
            }
            Text(
                "Bateria: temp. N/D (PID OEM não disponível no OBD genérico).",
                color = MutedText.copy(alpha = 0.8f),
                fontSize = 9.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            OutlinedButton(
                onClick = onChooseObd,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Selecionar adaptador OBD-II", fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun SensorValue(label: String, value: String) {
    Column {
        Text(label, color = MutedText, fontSize = 9.sp)
        Text(value, color = MainText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun QuickLaunchBar(
    shortcuts: List<AppShortcut>,
    onLaunchApp: (String) -> Unit,
    onDial: () -> Unit,
    onOpenBluetoothSettings: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        shortcuts.forEach { shortcut ->
            Button(
                onClick = { onLaunchApp(shortcut.packageName) },
                modifier = Modifier.width(112.dp).height(54.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = PanelLight, contentColor = MainText)
            ) {
                Text(shortcut.title, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Button(
            onClick = onDial,
            modifier = Modifier.width(112.dp).height(54.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = PanelLight, contentColor = MainText)
        ) {
            Text("Telefone", fontSize = 11.sp)
        }
        Button(
            onClick = onOpenBluetoothSettings,
            modifier = Modifier.width(112.dp).height(54.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = PanelLight, contentColor = MainText)
        ) {
            Text("Bluetooth", fontSize = 11.sp)
        }
    }
}

@Composable
private fun PlaybackButton(
    label: String,
    onClick: () -> Unit,
    description: String,
    prominent: Boolean = false
) {
    Button(
        onClick = onClick,
        modifier = Modifier
            .padding(horizontal = 8.dp)
            .size(if (prominent) 54.dp else 44.dp)
            .clip(CircleShape)
            .semantics { contentDescription = description },
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (prominent) SeaBlue else PanelLight,
            contentColor = if (prominent) Graphite else MainText
        )
    ) {
        Text(label, fontSize = if (prominent) 20.sp else 14.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun HatchbackIllustration(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val width = size.width
        val height = size.height
        val body = Path().apply {
            moveTo(width * 0.16f, height * 0.66f)
            lineTo(width * 0.22f, height * 0.53f)
            lineTo(width * 0.32f, height * 0.48f)
            lineTo(width * 0.39f, height * 0.29f)
            quadraticTo(width * 0.42f, height * 0.20f, width * 0.50f, height * 0.20f)
            lineTo(width * 0.69f, height * 0.20f)
            quadraticTo(width * 0.75f, height * 0.21f, width * 0.80f, height * 0.35f)
            lineTo(width * 0.88f, height * 0.48f)
            lineTo(width * 0.91f, height * 0.63f)
            quadraticTo(width * 0.90f, height * 0.72f, width * 0.83f, height * 0.74f)
            lineTo(width * 0.21f, height * 0.74f)
            quadraticTo(width * 0.15f, height * 0.73f, width * 0.16f, height * 0.66f)
            close()
        }
        drawPath(
            path = body,
            brush = Brush.verticalGradient(
                listOf(Color(0xFFF0F4F6), Color(0xFF9AA7AE), Color(0xFF606D76)),
                startY = height * 0.2f,
                endY = height * 0.76f
            )
        )
        drawPath(path = body, color = SeaBlue.copy(alpha = 0.45f), style = Stroke(width = 2.dp.toPx()))
        val windows = Path().apply {
            moveTo(width * 0.37f, height * 0.47f)
            lineTo(width * 0.43f, height * 0.28f)
            quadraticTo(width * 0.45f, height * 0.25f, width * 0.50f, height * 0.25f)
            lineTo(width * 0.54f, height * 0.47f)
            close()
            moveTo(width * 0.57f, height * 0.47f)
            lineTo(width * 0.56f, height * 0.25f)
            lineTo(width * 0.68f, height * 0.25f)
            quadraticTo(width * 0.72f, height * 0.27f, width * 0.76f, height * 0.40f)
            lineTo(width * 0.80f, height * 0.47f)
            close()
        }
        drawPath(windows, color = Color(0xFF24323D))
        drawLine(
            color = Color(0xFF53616B),
            start = Offset(width * 0.55f, height * 0.49f),
            end = Offset(width * 0.55f, height * 0.67f),
            strokeWidth = 2.dp.toPx()
        )
        drawRoundRect(
            color = SeaBlue.copy(alpha = 0.85f),
            topLeft = Offset(width * 0.18f, height * 0.55f),
            size = Size(width * 0.025f, height * 0.07f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx())
        )
        drawRoundRect(
            color = Color(0xFFFF7F78),
            topLeft = Offset(width * 0.865f, height * 0.55f),
            size = Size(width * 0.025f, height * 0.07f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx())
        )
        for (x in listOf(0.31f, 0.73f)) {
            drawCircle(
                color = Color(0xFF12191F),
                radius = height * 0.135f,
                center = Offset(width * x, height * 0.72f)
            )
            drawCircle(
                color = Color(0xFFBBC5CA),
                radius = height * 0.063f,
                center = Offset(width * x, height * 0.72f)
            )
        }
    }
}
