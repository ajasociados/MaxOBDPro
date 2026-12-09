package com.maxobdpro.app.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.BluetoothSearching
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Eco
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maxobdpro.app.model.LivePid
import com.maxobdpro.app.model.ModuleStatus
import com.maxobdpro.app.model.VehicleModule

private enum class SubPage {
    NONE,
    MONITORS_IM,
    BATTERY_HEALTH,
    PERFORMANCE_0_100,
    COLORADO_GUIDE,
    VEHICLE_SEARCH
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MaxOBDProApp(viewModel: ScannerViewModel) {
    val state by viewModel.uiState.collectAsState()
    var selectedTab by remember { mutableIntStateOf(0) }
    var previousTab by remember { mutableIntStateOf(0) }
    var subPage by remember { mutableStateOf(SubPage.NONE) }
    val context = LocalContext.current

    fun navigateTo(tab: Int) {
        subPage = SubPage.NONE
        if (tab != selectedTab) {
            previousTab = selectedTab
            selectedTab = tab
        }
    }

    fun goBack() {
        if (subPage != SubPage.NONE) {
            subPage = SubPage.NONE
        } else if (selectedTab != 0) {
            selectedTab = if (previousTab != selectedTab) previousTab else 0
            previousTab = 0
        }
    }

    BackHandler(enabled = subPage != SubPage.NONE || selectedTab != 0) {
        goBack()
    }

    val btPermissions = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted.values.all { it }) {
            viewModel.refreshBluetoothDevices()
        } else {
            Toast.makeText(context, "Se necesitan permisos Bluetooth para buscar el MaxOBD.", Toast.LENGTH_LONG).show()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AppleLiquidBackground()

        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.White.copy(alpha = 0.55f),
                        titleContentColor = AutoColors.TextPrimary
                    ),
                    navigationIcon = {
                        if (subPage != SubPage.NONE || selectedTab != 0) {
                            IconButton(onClick = { goBack() }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Regresar",
                                    tint = AutoColors.PrimaryCyan
                                )
                            }
                        }
                    },
                    title = {
                        val pageTitle = when (subPage) {
                            SubPage.MONITORS_IM -> "Monitores de Emisiones"
                            SubPage.BATTERY_HEALTH -> "Batería y Alternador"
                            SubPage.PERFORMANCE_0_100 -> "Rendimiento 0–100 km/h"
                            SubPage.COLORADO_GUIDE -> "Guía Colorado 2016"
                            SubPage.VEHICLE_SEARCH -> "Buscar / Cambiar Vehículo"
                            SubPage.NONE -> "AutoDiag Pro"
                        }
                        Column {
                            Text(pageTitle, fontWeight = FontWeight.Bold, fontSize = 19.sp, color = AutoColors.TextPrimary)
                            Text(
                                text = "${state.vehicle.year} ${state.vehicle.make} ${state.vehicle.model}",
                                fontSize = 11.sp,
                                color = AutoColors.TextSecondary
                            )
                        }
                    },
                    actions = {
                        val badgeColor = if (state.isConnected) AutoColors.OkGreen else AutoColors.TextSecondary
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .padding(end = 12.dp)
                                .clip(RoundedCornerShape(50))
                                .background(Color.White.copy(alpha = 0.72f))
                                .border(1.dp, badgeColor.copy(alpha = 0.50f), RoundedCornerShape(50))
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(badgeColor)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (state.isConnected) "CONECTADO" else "LISTO",
                                color = if (state.isConnected) Color(0xFF15803D) else AutoColors.TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                )
            },
            bottomBar = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 28.dp
                    ) {
                        NavigationBar(
                            containerColor = Color.Transparent,
                            tonalElevation = 0.dp
                        ) {
                            val navColors = NavigationBarItemDefaults.colors(
                                selectedIconColor = AutoColors.PrimaryCyan,
                                selectedTextColor = AutoColors.PrimaryCyan,
                                indicatorColor = AutoColors.PrimaryCyan.copy(alpha = 0.14f),
                                unselectedIconColor = AutoColors.TextSecondary,
                                unselectedTextColor = AutoColors.TextSecondary
                            )
                            NavigationBarItem(
                                selected = selectedTab == 0 && subPage == SubPage.NONE,
                                onClick = { navigateTo(0) },
                                colors = navColors,
                                icon = { Icon(Icons.Default.Bluetooth, contentDescription = null) },
                                label = { Text("Inicio", fontSize = 11.sp) }
                            )
                            NavigationBarItem(
                                selected = selectedTab == 1 && subPage == SubPage.NONE,
                                onClick = { navigateTo(1) },
                                colors = navColors,
                                icon = { Icon(Icons.Default.Memory, contentDescription = null) },
                                label = { Text("Módulos", fontSize = 11.sp) }
                            )
                            NavigationBarItem(
                                selected = selectedTab == 2 && subPage == SubPage.NONE,
                                onClick = { navigateTo(2) },
                                colors = navColors,
                                icon = { Icon(Icons.Default.Speed, contentDescription = null) },
                                label = { Text("En Vivo", fontSize = 11.sp) }
                            )
                            NavigationBarItem(
                                selected = selectedTab == 3 && subPage == SubPage.NONE,
                                onClick = {
                                    viewModel.rebuildReportText()
                                    navigateTo(3)
                                },
                                colors = navColors,
                                icon = { Icon(Icons.Default.Description, contentDescription = null) },
                                label = { Text("Reportes", fontSize = 11.sp) }
                            )
                        }
                    }
                }
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                StatusBanner(state.statusMessage, state.isConnecting || state.isScanningModules || state.isUpdatingDb)

                when (subPage) {
                    SubPage.MONITORS_IM -> MonitorsSubPage(state, onRefresh = viewModel::scanAllModules)
                    SubPage.BATTERY_HEALTH -> BatterySubPage(state, onRunCheck = viewModel::runBatteryHealthCheck)
                    SubPage.PERFORMANCE_0_100 -> PerformanceSubPage(state, onToggle = viewModel::toggleZeroToHundredTest)
                    SubPage.COLORADO_GUIDE -> ColoradoGuideSubPage()
                    SubPage.VEHICLE_SEARCH -> VehicleSearchSubPage(
                        state = state,
                        onSearchVin = viewModel::searchVehicleByVin,
                        onSearchMakeYear = viewModel::searchVehicleMultiSource,
                        onSelectVehicle = { profile ->
                            viewModel.selectVehicleProfile(profile)
                            subPage = SubPage.NONE
                        }
                    )
                    SubPage.NONE -> {
                        when (selectedTab) {
                            0 -> ConnectionTab(
                                state = state,
                                onScanBt = { permLauncher.launch(btPermissions) },
                                onConnectDevice = viewModel::connectDevice,
                                onConnectSimulator = viewModel::connectSimulator,
                                onDisconnect = viewModel::disconnect,
                                onUpdateDb = viewModel::checkOnlineUpdates,
                                onFeedUrlChange = viewModel::updateDbFeedUrl,
                                onOpenTab = { navigateTo(it) },
                                onOpenSubPage = { subPage = it }
                            )
                            1 -> ModulesTab(
                                state = state,
                                onRescan = viewModel::scanAllModules,
                                onClearDtcs = viewModel::clearAllDtcs
                            )
                            2 -> LiveTab(
                                state = state,
                                onToggleLive = viewModel::toggleLivePolling
                            )
                            3 -> ReportsTab(
                                state = state,
                                onRefreshReport = { viewModel.rebuildReportText() },
                                onSavePdf = {
                                    viewModel.savePdfReport()
                                        .onSuccess { path ->
                                            Toast.makeText(context, "PDF guardado en $path", Toast.LENGTH_LONG).show()
                                        }
                                        .onFailure { err ->
                                            Toast.makeText(context, "Error guardando PDF: ${err.message}", Toast.LENGTH_LONG).show()
                                        }
                                },
                                onSharePdf = { fileName ->
                                    runCatching {
                                        val intent = viewModel.createPdfShareIntent(fileName)
                                        context.startActivity(android.content.Intent.createChooser(intent, "Compartir Reporte PDF"))
                                    }.onFailure { err ->
                                        Toast.makeText(context, "Error compartiendo PDF: ${err.message}", Toast.LENGTH_LONG).show()
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppleLiquidBackground() {
    Canvas(modifier = Modifier.fillMaxSize()) {
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color(0xFFE5EEFC),
                    Color(0xFFF6F9FF),
                    Color(0xFFE3ECFA)
                )
            )
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFF60A5FA).copy(alpha = 0.28f), Color.Transparent),
                center = Offset(size.width * 0.14f, size.height * 0.12f),
                radius = size.width * 0.72f
            ),
            radius = size.width * 0.72f,
            center = Offset(size.width * 0.14f, size.height * 0.12f)
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFF818CF8).copy(alpha = 0.22f), Color.Transparent),
                center = Offset(size.width * 0.88f, size.height * 0.42f),
                radius = size.width * 0.65f
            ),
            radius = size.width * 0.65f,
            center = Offset(size.width * 0.88f, size.height * 0.42f)
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFF34D399).copy(alpha = 0.18f), Color.Transparent),
                center = Offset(size.width * 0.22f, size.height * 0.84f),
                radius = size.width * 0.58f
            ),
            radius = size.width * 0.58f,
            center = Offset(size.width * 0.22f, size.height * 0.84f)
        )
    }
}

@Composable
private fun StatusBanner(message: String, loading: Boolean) {
    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp),
        cornerRadius = 16.dp
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(text = message, color = AutoColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            if (loading) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)),
                    color = AutoColors.PrimaryCyan,
                    trackColor = AutoColors.PrimaryCyan.copy(alpha = 0.18f)
                )
            }
        }
    }
}

@Composable
private fun ConnectionTab(
    state: ScannerUiState,
    onScanBt: () -> Unit,
    onConnectDevice: (com.maxobdpro.app.model.DiscoveredDevice) -> Unit,
    onConnectSimulator: () -> Unit,
    onDisconnect: () -> Unit,
    onUpdateDb: () -> Unit,
    onFeedUrlChange: (String) -> Unit,
    onOpenTab: (Int) -> Unit,
    onOpenSubPage: (SubPage) -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.DirectionsCar, contentDescription = null, tint = AutoColors.PrimaryCyan)
                        Spacer(Modifier.width(8.dp))
                        Text("Tu Camioneta", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = AutoColors.TextPrimary)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("${state.vehicle.year} ${state.vehicle.make} ${state.vehicle.model}", fontWeight = FontWeight.SemiBold, color = AutoColors.TextPrimary)
                    Text("Motor: ${state.vehicle.engine}", color = AutoColors.TextSecondary, fontSize = 13.sp)
                    Text("VIN: ${state.vehicle.vin}", color = AutoColors.TextSecondary, fontSize = 13.sp)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Voltaje: ${state.vehicle.batteryVoltage}  •  Protocolo: ${state.vehicle.protocol}",
                        color = AutoColors.PrimaryCyan,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Check Engine (MIL): ${if (state.readiness.milOn) "ENCENDIDA" else "APAGADA"}  •  Monitores listos: ${state.readiness.monitorsReady}",
                        color = if (state.readiness.milOn) AutoColors.FaultRed else Color(0xFF15803D),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { onOpenSubPage(SubPage.VEHICLE_SEARCH) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Buscar / Cambiar Vehículo (3+ Fuentes)", color = AutoColors.PrimaryCyan, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        item {
            Text(
                "Aplicaciones de Diagnóstico",
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                color = AutoColors.TextPrimary,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    QuickAppTile(
                        title = "Computadoras",
                        subtitle = "Leer / Borrar DTC",
                        icon = Icons.Default.Memory,
                        accent = AutoColors.PrimaryCyan,
                        modifier = Modifier.weight(1f),
                        onClick = { onOpenTab(1) }
                    )
                    QuickAppTile(
                        title = "Sensores",
                        subtitle = "Gráficas en Vivo",
                        icon = Icons.Default.Speed,
                        accent = AutoColors.AccentIndigo,
                        modifier = Modifier.weight(1f),
                        onClick = { onOpenTab(2) }
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    QuickAppTile(
                        title = "Emisiones I/M",
                        subtitle = "Monitores Smog",
                        icon = Icons.Default.Eco,
                        accent = Color(0xFF15803D),
                        modifier = Modifier.weight(1f),
                        onClick = { onOpenSubPage(SubPage.MONITORS_IM) }
                    )
                    QuickAppTile(
                        title = "Batería / Carga",
                        subtitle = "Voltaje Alternador",
                        icon = Icons.Default.BatteryChargingFull,
                        accent = AutoColors.WarningAmber,
                        modifier = Modifier.weight(1f),
                        onClick = { onOpenSubPage(SubPage.BATTERY_HEALTH) }
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    QuickAppTile(
                        title = "0–100 km/h",
                        subtitle = "Prueba Aceleración",
                        icon = Icons.Default.Timer,
                        accent = AutoColors.FaultRed,
                        modifier = Modifier.weight(1f),
                        onClick = { onOpenSubPage(SubPage.PERFORMANCE_0_100) }
                    )
                    QuickAppTile(
                        title = "Guía Colorado",
                        subtitle = "6L50 / MyLink / LFX",
                        icon = Icons.Default.Build,
                        accent = AutoColors.PrimaryCyan,
                        modifier = Modifier.weight(1f),
                        onClick = { onOpenSubPage(SubPage.COLORADO_GUIDE) }
                    )
                }
            }
        }

        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Escáner MaxOBD (Bluetooth / BLE)", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = AutoColors.TextPrimary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onScanBt,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = AutoColors.PrimaryCyan)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.BluetoothSearching, contentDescription = null, modifier = Modifier.size(18.dp), tint = Color.White)
                            Spacer(Modifier.width(6.dp))
                            Text("Buscar MaxOBD", color = Color.White, fontWeight = FontWeight.SemiBold)
                        }
                        if (state.isConnected) {
                            OutlinedButton(
                                onClick = onDisconnect,
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text("Desconectar", color = AutoColors.FaultRed, fontWeight = FontWeight.SemiBold)
                            }
                        } else {
                            OutlinedButton(
                                onClick = onConnectSimulator,
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text("Modo Demo", color = AutoColors.PrimaryCyan, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }

                    if (state.discoveredDevices.isEmpty()) {
                        Text(
                            "Presiona 'Buscar MaxOBD' para ver dispositivos Bluetooth y BLE, o prueba con 'Modo Demo'.",
                            color = AutoColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    } else {
                        state.discoveredDevices.forEach { dev ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color.White.copy(alpha = 0.65f))
                                    .border(1.dp, Color.White.copy(alpha = 0.9f), RoundedCornerShape(14.dp))
                                    .clickable { onConnectDevice(dev) }
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(dev.name, fontWeight = FontWeight.SemiBold, color = AutoColors.TextPrimary)
                                    Text(
                                        "${dev.address} • ${if (dev.isBle) "BLE 5.x" else "BT Classic"}",
                                        color = AutoColors.TextSecondary,
                                        fontSize = 11.sp
                                    )
                                }
                                Text("Conectar", color = AutoColors.PrimaryCyan, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
        }

        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.CloudDownload, contentDescription = null, tint = AutoColors.PrimaryCyan)
                        Spacer(Modifier.width(8.dp))
                        Text("Actualización en Línea (Base DTC)", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = AutoColors.TextPrimary)
                    }
                    Text(
                        "Códigos en catálogo: ${state.dbStatus.totalCodes} • Última: ${state.dbStatus.lastUpdated}",
                        color = AutoColors.TextSecondary,
                        fontSize = 12.sp
                    )
                    OutlinedTextField(
                        value = state.dbFeedUrl,
                        onValueChange = onFeedUrlChange,
                        label = { Text("URL catálogo JSON en Internet") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = onUpdateDb,
                        enabled = !state.isUpdatingDb,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (state.isUpdatingDb) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text("Buscar y Descargar Actualizaciones")
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickAppTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    GlassCard(
        modifier = modifier.clickable { onClick() },
        cornerRadius = 20.dp
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column {
                Text(title, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = AutoColors.TextPrimary)
                Text(subtitle, fontSize = 11.sp, color = AutoColors.TextSecondary)
            }
        }
    }
}

@Composable
private fun MonitorsSubPage(state: ScannerUiState, onRefresh: () -> Unit) {
    LazyColumn(
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Estado de Inspección / Emisiones (I/M)", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = AutoColors.TextPrimary)
                    Text(
                        "Listos: ${state.readiness.monitorsReady}  •  Pendientes: ${state.readiness.monitorsIncomplete}",
                        color = AutoColors.PrimaryCyan,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    )
                    Button(
                        onClick = onRefresh,
                        enabled = state.isConnected,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Actualizar Monitores")
                    }
                }
            }
        }
        items(state.readiness.items) { mon ->
            GlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 16.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(mon.nameEs, fontWeight = FontWeight.Medium, color = AutoColors.TextPrimary, fontSize = 13.sp)
                    Text(
                        text = if (mon.ready) "LISTO" else "PENDIENTE",
                        color = if (mon.ready) Color(0xFF15803D) else Color(0xFFB45309),
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun BatterySubPage(state: ScannerUiState, onRunCheck: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Salud de Batería y Alternador", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = AutoColors.TextPrimary)
                Text(
                    "Voltaje actual: ${state.vehicle.batteryVoltage}",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = AutoColors.PrimaryCyan
                )
                Text(state.batteryCheckSummary, fontSize = 13.sp, color = AutoColors.TextPrimary)
                Text(
                    "Referencia: Motor apagado 12.4V–12.7V | Motor encendido 13.6V–14.6V",
                    fontSize = 11.sp,
                    color = AutoColors.TextSecondary
                )
                Button(
                    onClick = onRunCheck,
                    enabled = state.isConnected,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Medir Batería / Alternador Ahora")
                }
            }
        }
    }
}

@Composable
private fun PerformanceSubPage(state: ScannerUiState, onToggle: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Cronómetro 0–100 km/h", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = AutoColors.TextPrimary)
                Text(
                    state.zeroToHundredSec,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = AutoColors.PrimaryCyan
                )
                Text(
                    "Úsalo únicamente en vía segura. Inicia automáticamente al superar 3 km/h.",
                    fontSize = 12.sp,
                    color = AutoColors.TextSecondary
                )
                Button(
                    onClick = onToggle,
                    enabled = state.isConnected,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (state.isMeasuringZeroToHundred) AutoColors.FaultRed else AutoColors.OkGreen
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        if (state.isMeasuringZeroToHundred) "Detener Prueba" else "Iniciar Prueba 0–100 km/h",
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun VehicleSearchSubPage(
    state: ScannerUiState,
    onSearchVin: (String) -> Unit,
    onSearchMakeYear: (String, String) -> Unit,
    onSelectVehicle: (com.maxobdpro.app.model.VehicleProfile) -> Unit
) {
    var vinQuery by remember { mutableStateOf("") }
    var makeQuery by remember { mutableStateOf("") }
    var yearQuery by remember { mutableStateOf("2020") }

    LazyColumn(
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Fuente 1: Buscar por VIN (NHTSA EE.UU.)", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = AutoColors.TextPrimary)
                    OutlinedTextField(
                        value = vinQuery,
                        onValueChange = { vinQuery = it.uppercase() },
                        label = { Text("Ingresa VIN (17 caracteres)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = { onSearchVin(vinQuery) },
                        enabled = !state.isSearchingVehicles && vinQuery.trim().length >= 11,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Decodificar VIN en Línea")
                    }
                }
            }
        }

        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Fuentes 2, 3 y 4: Buscar por Marca y Año", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = AutoColors.TextPrimary)
                    Text(
                        "Consulta simultáneamente NHTSA Catálogo, CarQuery Internacional y Catálogo Local.",
                        fontSize = 11.sp,
                        color = AutoColors.TextSecondary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = makeQuery,
                            onValueChange = { makeQuery = it },
                            label = { Text("Marca (ej. Toyota)") },
                            singleLine = true,
                            modifier = Modifier.weight(1.4f)
                        )
                        OutlinedTextField(
                            value = yearQuery,
                            onValueChange = { yearQuery = it.filter { ch -> ch.isDigit() }.take(4) },
                            label = { Text("Año") },
                            singleLine = true,
                            modifier = Modifier.weight(0.8f)
                        )
                    }
                    Button(
                        onClick = { onSearchMakeYear(makeQuery, yearQuery) },
                        enabled = !state.isSearchingVehicles && makeQuery.isNotBlank(),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (state.isSearchingVehicles) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text("Buscar en 3 Fuentes")
                    }
                }
            }
        }

        item {
            Text(
                "Resultados y Vehículos Guardados (${state.vehicleSearchResults.size})",
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                color = AutoColors.TextPrimary,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }

        items(state.vehicleSearchResults) { item ->
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelectVehicle(item.profile) },
                cornerRadius = 18.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "${item.profile.year} ${item.profile.make} ${item.profile.model}",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            color = AutoColors.TextPrimary
                        )
                        Text(item.profile.engine, fontSize = 12.sp, color = AutoColors.TextSecondary)
                        Text(item.sourceName, fontSize = 10.sp, color = AutoColors.PrimaryCyan, fontWeight = FontWeight.Medium)
                    }
                    Text("Usar", color = AutoColors.PrimaryCyan, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun ColoradoGuideSubPage() {
    LazyColumn(
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Especificaciones 2016 Colorado Z71 3.6L LFX", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = AutoColors.TextPrimary)
                    Text("• Aceite de motor: 5W-30 Full Synthetic dexos1 (6.0 cuartos / ~5.7 L)", fontSize = 12.sp, color = AutoColors.TextPrimary)
                    Text("• Transmisión 6L50: Fluido Dexron VI (servicio con filtro cada ~75,000 km)", fontSize = 12.sp, color = AutoColors.TextPrimary)
                    Text("• Combustible: Gasolina 87 octanos o E85 (FlexFuel)", fontSize = 12.sp, color = AutoColors.TextPrimary)
                }
            }
        }
        item {
            GlassCard(modifier = Modifier.fillMaxWidth(), accentBorder = AutoColors.WarningAmber) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Golpes en Transmisión 6L50", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Color(0xFFB45309))
                    Text("1. Revisa códigos en ECM/TCM primero (una falla sube la presión al máximo).", fontSize = 12.sp, color = AutoColors.TextPrimary)
                    Text("2. Cambia aceite Dexron VI + filtro bajando el cárter (no máquina de presión).", fontSize = 12.sp, color = AutoColors.TextPrimary)
                    Text("3. Si solo golpea en frío, revisa check balls/sellos del cuerpo de válvulas.", fontSize = 12.sp, color = AutoColors.TextPrimary)
                }
            }
        }
        item {
            GlassCard(modifier = Modifier.fillMaxWidth(), accentBorder = AutoColors.PrimaryCyan) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Pantalla MyLink (Toques Fantasmas)", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = AutoColors.PrimaryCyan)
                    Text("• No es fallo de software: el cristal táctil (digitizer) se despega por calor.", fontSize = 12.sp, color = AutoColors.TextPrimary)
                    Text("• Solución definitiva: reemplazar solo el conjunto LCD + Digitizer (DJ080PA-01A) sin programar.", fontSize = 12.sp, color = AutoColors.TextPrimary)
                }
            }
        }
    }
}

@Composable
private fun ModulesTab(
    state: ScannerUiState,
    onRescan: () -> Unit,
    onClearDtcs: () -> Unit
) {
    var showClearConfirm by remember { mutableStateOf(false) }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = Color.White.copy(alpha = 0.95f),
            title = { Text("¿Borrar códigos de falla?", color = AutoColors.TextPrimary) },
            text = {
                Text(
                    "Se enviará el comando de borrado (OBD-II Modo 04 y UDS 14) y se apagará la luz Check Engine. Haz esto solo después de guardar tu reporte.",
                    color = AutoColors.TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearConfirm = false
                        onClearDtcs()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AutoColors.FaultRed)
                ) {
                    Text("Sí, borrar códigos", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("Cancelar")
                }
            }
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onRescan,
                enabled = state.isConnected && !state.isScanningModules,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Escanear Módulos")
            }
            OutlinedButton(
                onClick = { showClearConfirm = true },
                enabled = state.isConnected && !state.isScanningModules,
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Default.DeleteSweep, contentDescription = null, tint = AutoColors.FaultRed, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Borrar DTC", color = AutoColors.FaultRed)
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (state.freezeFrame != null) {
                item {
                    val ff = state.freezeFrame
                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        accentBorder = AutoColors.WarningAmber
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Text("Freeze Frame (${ff.dtcCode})", fontWeight = FontWeight.Bold, color = Color(0xFFB45309))
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "RPM: ${ff.rpm} • Vel: ${ff.speedKmh} • Temp: ${ff.coolantTempC} • Carga: ${ff.engineLoadPct}",
                                fontSize = 12.sp,
                                color = AutoColors.TextPrimary
                            )
                            Text(
                                "MAP: ${ff.mapKpa} • STFT: ${ff.shortFuelTrimPct} • LTFT: ${ff.longFuelTrimPct}",
                                fontSize = 12.sp,
                                color = AutoColors.TextSecondary
                            )
                        }
                    }
                }
            }

            if (state.modules.isEmpty()) {
                item {
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "Conecta tu escáner (o el Modo Demo) para ver el estado de cada computadora del vehículo.",
                            color = AutoColors.TextSecondary,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                items(state.modules) { mod ->
                    ModuleCard(mod)
                }
            }
        }
    }
}

@Composable
private fun ModuleCard(mod: VehicleModule) {
    var expanded by remember { mutableStateOf(mod.dtcs.isNotEmpty()) }
    val (color, icon, label) = when (mod.status) {
        ModuleStatus.OK -> Triple(Color(0xFF15803D), Icons.Default.CheckCircle, "OK")
        ModuleStatus.FAULT -> Triple(AutoColors.FaultRed, Icons.Default.Error, "${mod.dtcs.size} FALLA(S)")
        ModuleStatus.PROTECTED_GATEWAY -> Triple(Color(0xFFB45309), Icons.Default.Lock, "GATEWAY GM")
        ModuleStatus.NO_RESPONSE -> Triple(AutoColors.TextSecondary, Icons.Default.Warning, "SIN RESPUESTA")
        ModuleStatus.NOT_SCANNED -> Triple(AutoColors.TextSecondary, Icons.Default.Memory, "PENDIENTE")
    }

    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded },
        accentBorder = if (mod.status == ModuleStatus.FAULT) AutoColors.FaultRed else null
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(mod.nameEs, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = AutoColors.TextPrimary)
                        Text("ID CAN: ${mod.txHeader} -> ${mod.rxHeader}", color = AutoColors.TextSecondary, fontSize = 11.sp)
                    }
                }
                Text(label, color = color, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }

            if (mod.rawNote.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(mod.rawNote, color = AutoColors.TextSecondary, fontSize = 12.sp)
            }

            if (expanded && mod.dtcs.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                mod.dtcs.forEach { dtc ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.65f))
                            .border(1.dp, Color.White.copy(alpha = 0.9f), RoundedCornerShape(14.dp))
                            .padding(10.dp)
                    ) {
                        Text(
                            "${dtc.code} [${dtc.state.labelEs}] — ${dtc.info.titleEs}",
                            color = AutoColors.FaultRed,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(dtc.info.descriptionEs, fontSize = 12.sp, color = AutoColors.TextPrimary)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Posibles causas: ${dtc.info.possibleCauses.joinToString(" • ")}",
                            color = AutoColors.TextSecondary,
                            fontSize = 11.sp
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "Qué revisar: ${dtc.info.recommendedChecks.joinToString(" • ")}",
                            color = AutoColors.PrimaryCyan,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveTab(
    state: ScannerUiState,
    onToggleLive: () -> Unit
) {
    val alerts = state.livePids.filter { it.isAlertTriggered }
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Sensores en Tiempo Real", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = AutoColors.TextPrimary)
            Button(
                onClick = onToggleLive,
                enabled = state.isConnected,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (state.isLivePolling) AutoColors.FaultRed else AutoColors.OkGreen
                )
            ) {
                Icon(
                    if (state.isLivePolling) Icons.Default.Stop else Icons.Default.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = Color.White
                )
                Spacer(Modifier.width(4.dp))
                Text(if (state.isLivePolling) "Pausar" else "Iniciar", color = Color.White, fontWeight = FontWeight.Bold)
            }
        }

        if (alerts.isNotEmpty()) {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                cornerRadius = 14.dp,
                accentBorder = AutoColors.FaultRed
            ) {
                Text(
                    "ALERTA: ${alerts.joinToString(", ") { "${it.nameEs} (${it.formattedValue})" }}",
                    color = AutoColors.FaultRed,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(10.dp)
                )
            }
            Spacer(Modifier.height(8.dp))
        }

        if (state.livePids.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Presiona 'Iniciar' para leer sensores en vivo.", color = AutoColors.TextSecondary)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(state.livePids) { pid ->
                    LivePidCard(pid)
                }
            }
        }
    }
}

@Composable
private fun LivePidCard(pid: LivePid) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 20.dp,
        accentBorder = if (pid.isAlertTriggered) AutoColors.FaultRed else null
    ) {
        Column(Modifier.padding(13.dp)) {
            Text(pid.nameEs, color = AutoColors.TextSecondary, fontSize = 11.sp, maxLines = 1)
            Spacer(Modifier.height(4.dp))
            Text(
                pid.formattedValue,
                color = if (pid.isAlertTriggered) AutoColors.FaultRed else AutoColors.TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp
            )
            Spacer(Modifier.height(8.dp))
            SparklineChart(
                values = pid.history,
                lineColor = if (pid.isAlertTriggered) AutoColors.FaultRed else AutoColors.PrimaryCyan,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
            )
        }
    }
}

@Composable
private fun SparklineChart(values: List<Float>, lineColor: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        if (values.size < 2) return@Canvas
        val min = values.minOrNull() ?: 0f
        val max = values.maxOrNull() ?: 1f
        val range = (max - min).takeIf { it > 0.001f } ?: 1f
        val stepX = size.width / (values.size - 1).coerceAtLeast(1)

        val path = Path()
        values.forEachIndexed { idx, v ->
            val x = idx * stepX
            val y = size.height - ((v - min) / range) * size.height
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path = path, color = lineColor, style = Stroke(width = 3.5f))
        val lastX = (values.size - 1) * stepX
        val lastY = size.height - ((values.last() - min) / range) * size.height
        drawCircle(color = lineColor.copy(alpha = 0.28f), radius = 9f, center = Offset(lastX, lastY))
        drawCircle(color = lineColor, radius = 5f, center = Offset(lastX, lastY))
    }
}

@Composable
private fun ReportsTab(
    state: ScannerUiState,
    onRefreshReport: () -> String,
    onSavePdf: () -> Unit,
    onSharePdf: (String?) -> Unit
) {
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Reportes PDF y Diagnóstico", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = AutoColors.TextPrimary)
        Text(
            "Guarda el reporte en Descargas (PDF), compártelo por WhatsApp/Email o cópialo para analizarlo aquí.",
            color = AutoColors.TextSecondary,
            fontSize = 12.sp
        )

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(
                onClick = onSavePdf,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AutoColors.OkGreen)
            ) {
                Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White)
                Spacer(Modifier.width(4.dp))
                Text("Guardar PDF", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
            Button(
                onClick = { onSharePdf(null) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AutoColors.PrimaryCyan)
            ) {
                Text("Compartir PDF", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
            OutlinedButton(
                onClick = {
                    val freshText = onRefreshReport()
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("Reporte AutoDiag", freshText))
                    Toast.makeText(context, "Reporte copiado. ¡Pégalo en el chat!", Toast.LENGTH_LONG).show()
                },
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Copiar", fontSize = 12.sp)
            }
        }

        if (state.savedPdfNames.isNotEmpty()) {
            GlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 16.dp) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("PDFs Guardados (${state.savedPdfNames.size})", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = AutoColors.TextPrimary)
                    state.savedPdfNames.take(4).forEach { name ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.65f))
                                .clickable { onSharePdf(name) }
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(name, fontSize = 11.sp, color = AutoColors.TextPrimary, modifier = Modifier.weight(1f))
                            Text("Compartir", fontSize = 11.sp, color = AutoColors.PrimaryCyan, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        GlassCard(modifier = Modifier.fillMaxSize()) {
            Text(
                text = state.latestReportText.ifBlank { "Genera un escaneo para ver el reporte aquí." },
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = AutoColors.TextPrimary,
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp)
            )
        }
    }
}
