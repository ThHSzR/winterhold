package br.eng.thsouza.winterhold

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.text.selection.SelectionContainer
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Ink = Color(0xFF111820)
private val Panel = Color(0xFF1D2830)
private val PanelLight = Color(0xFF29404A)
private val Ice = Color(0xFF7EDBD2)
private val Muted = Color(0xFFA9C2C9)
private val Amber = Color(0xFFFFBC73)
private val Red = Color(0xFFFF8297)

private fun environmentIcon(code: String) = when (code) {
    "classroom" -> "🏫"; "lab" -> "🧪"; "office" -> "🏢"; "server" -> "🖥️"; else -> "❄️"
}

private val WinterholdColors = darkColorScheme(
    primary = Ice,
    onPrimary = Ink,
    secondary = Amber,
    background = Ink,
    onBackground = Color(0xFFF0F8F9),
    surface = Panel,
    onSurface = Color(0xFFF0F8F9),
    surfaceVariant = PanelLight,
    onSurfaceVariant = Muted,
    outline = Color(0xFF44606A),
    error = Red
)

@Composable
private fun PrototypeLoginScreen() {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    Surface(Modifier.fillMaxSize(), color = Ink) {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("Winterhold", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Ice)
            Spacer(Modifier.height(18.dp))
            Text("Contas demo: admin/admin · aluno/aluno · professor/professor · staff/staff",
                color = Amber, fontSize = 12.sp)
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(username, { username = it }, label = { Text("Usuário") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(password, { password = it }, label = { Text("Senha") },
                singleLine = true, visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth())
            if (DemoCentral.currentLoginError.isNotBlank()) {
                Text(DemoCentral.currentLoginError, color = Red)
            }
            Button(
                onClick = { DemoCentral.loginLocal(username, password) },
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
            ) { Text("Entrar") }
            Text("Contas locais de protótipo em JSON. O staff demo precisa de WhatsApp configurado para portas não elétricas. Não usar em produção.",
                color = Muted, fontSize = 12.sp)
        }
    }
}

private enum class Screen(val label: String, val icon: ImageVector) {
    HOME("Início", Icons.Outlined.Home),
    ENVIRONMENTS("Ambientes", Icons.Outlined.Place),
    HISTORY("Histórico", Icons.Outlined.History),
    TESTS("Testes", Icons.Outlined.Bolt),
    ALERTS("Alertas", Icons.Outlined.Notifications),
    PEOPLE("Equipe", Icons.Outlined.Groups),
    SETTINGS("Ajustes", Icons.Outlined.Settings)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WinterholdApp(store: DemoStore = remember { DemoStore() }) {
    var screen by remember { mutableStateOf(Screen.HOME) }
    val context = LocalContext.current
    LaunchedEffect(Unit) { DemoCentral.prepare(context.applicationContext) }
    LaunchedEffect(DemoCentral.currentUserRole) { screen = Screen.HOME }

    MaterialTheme(colorScheme = WinterholdColors) {
        if (DemoCentral.currentUserRole.isBlank()) {
            PrototypeLoginScreen()
            return@MaterialTheme
        }
        Scaffold(
            containerColor = Ink,
            topBar = {
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(30.dp).clip(RoundedCornerShape(9.dp)).background(Ice),
                                contentAlignment = Alignment.Center) {
                                Text("W", color = Ink, fontWeight = FontWeight.Black)
                            }
                            Spacer(Modifier.width(10.dp))
                            Text("WINTERHOLD", fontWeight = FontWeight.Bold, fontSize = 16.sp,
                                letterSpacing = 1.5.sp)
                        }
                    },
                    actions = {
                        if (DemoCentral.currentUserRole == "admin" && screen == Screen.ALERTS) {
                            TextButton(onClick = { screen = Screen.PEOPLE }) { Text("Equipe") }
                        }
                        TextButton(onClick = { DemoCentral.logoutLocal(); screen = Screen.HOME }) {
                            Text("Sair")
                        }
                        if (DemoCentral.currentUserRole == "admin" && screen != Screen.SETTINGS) {
                            IconButton(onClick = { screen = Screen.SETTINGS }) {
                                Icon(Icons.Outlined.Settings, contentDescription = "Abrir ajustes")
                            }
                        } else if (screen == Screen.SETTINGS) {
                            TextButton(onClick = { screen = Screen.HOME }) { Text("Fechar") }
                        }
                    }
                )
            },
            bottomBar = {
                NavigationBar(containerColor = Panel) {
                    val roleScreens = when (DemoCentral.currentUserRole) {
                        "student" -> listOf(Screen.HOME)
                        "professor", "staff" -> listOf(Screen.HOME, Screen.ENVIRONMENTS)
                        "admin" -> listOf(Screen.HOME, Screen.ENVIRONMENTS, Screen.TESTS,
                            Screen.ALERTS, Screen.HISTORY)
                        else -> listOf(Screen.HOME)
                    }
                    roleScreens.forEach { item ->
                        NavigationBarItem(
                            selected = screen == item,
                            onClick = { screen = item },
                            icon = { Icon(item.icon, contentDescription = null) },
                            label = { Text(item.label) }
                        )
                    }
                }
            }
        ) { padding ->
            val modifier = Modifier.fillMaxSize().padding(padding)
            when (screen) {
                Screen.HOME -> HomeScreen(store, modifier,
                    onAlerts = { screen = Screen.ALERTS }, onHistory = { screen = Screen.HISTORY }, onEnvironments = { screen = Screen.ENVIRONMENTS })
                Screen.ENVIRONMENTS -> EnvironmentsScreen(store, modifier)
                Screen.HISTORY -> HistoryScreen(store, modifier)
                Screen.TESTS -> PhysicalTestsScreen(store, modifier)
                Screen.ALERTS -> AlertsScreen(store, modifier)
                Screen.PEOPLE -> PeopleScreen(store, modifier)
                Screen.SETTINGS -> SettingsScreen(store, modifier)
            }
        }
    }
}

@Composable
private fun PhysicalTestsScreen(store: DemoStore, modifier: Modifier) {
    val deviceIds = (store.environments.keys + DemoCentral.testPresence.keys +
        DemoCentral.testIrSignals.keys + DemoCentral.testRelayStates.keys + store.learnedIrSignals.keys +
        store.acRemotes.keys + DemoCentral.supportedAcProtocols.keys)
        .distinct().sortedBy { store.environments[it]?.name ?: it }
    var selectedId by remember { mutableStateOf<String?>(null) }
    val deviceId = selectedId?.takeIf { id -> id in deviceIds }
        ?: store.selectedDeviceId?.takeIf { id -> id in deviceIds }
        ?: deviceIds.firstOrNull()
    val profile = deviceId?.let(store.environments::get)
    val latest = deviceId?.let { id -> store.liveReadings.firstOrNull { it.deviceId == id } }
    val presence = deviceId?.let(DemoCentral.testPresence::get)
    val signal = deviceId?.let(DemoCentral.testIrSignals::get)
    val learnedIr = deviceId?.let(store.learnedIrSignals::get)
    val relay = deviceId?.let(DemoCentral.testRelayStates::get)
    val relayConfirmed = deviceId?.let { DemoCentral.canToggleTestRelay(it) } == true

    LazyColumn(modifier, contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { PageTitle("Testes físicos", "Sensores, receptor IR e relé via MQTT") }
        item {
            PanelCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Conexão MQTT", color = Muted, modifier = Modifier.weight(1f))
                        StatusPill(if (DemoCentral.mqttStatus.startsWith("Recebendo")) "ATIVA" else "INDISPONÍVEL",
                            if (DemoCentral.mqttStatus.startsWith("Recebendo")) Ice else Red)
                    }
                    Text(DemoCentral.mqttStatus, color = Muted, fontSize = 12.sp)
                }
            }
        }
        if (deviceIds.isNotEmpty()) item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(deviceIds, key = { it }) { id ->
                    val device = store.environments[id]
                    FilterChip(selected = id == deviceId,
                        onClick = { selectedId = id },
                        label = { Text(if (device == null) id else "${environmentIcon(device.icon)} ${device.name}") })
                }
            }
        }
        if (deviceId == null) {
            item {
                PanelCard {
                    Text("Aguardando o primeiro pacote MQTT de um dispositivo. Confira se a central está ativa e se o ESP usa as mesmas credenciais da tela Ajustes.",
                        color = Muted)
                }
            }
        } else {
            item {
                Text("Dispositivo: ${profile?.name ?: deviceId} · $deviceId",
                    color = Muted, fontSize = 12.sp)
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TestMetricCard("Temperatura", formatValue(latest?.temperature), "°C",
                        Icons.Outlined.Thermostat, Modifier.weight(1f))
                    TestMetricCard("Umidade", formatValue(latest?.humidity), "%",
                        Icons.Outlined.WaterDrop, Modifier.weight(1f))
                }
            }
            item {
                PanelCard {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Ar-condicionado ${DemoCentral.acProtocolFor(deviceId)}", fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f))
                            StatusPill(if (DemoCentral.acPowerFor(deviceId)) "LIGADO" else "DESLIGADO",
                                if (DemoCentral.acPowerFor(deviceId)) Ice else Muted)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { DemoCentral.sendTestAc(deviceId, true) },
                                enabled = deviceId != null && DemoCentral.canControlAc(deviceId),
                                modifier = Modifier.weight(1f)
                            ) { Text("Ligar") }
                            OutlinedButton(
                                onClick = { DemoCentral.sendTestAc(deviceId, false) },
                                enabled = deviceId != null && DemoCentral.canControlAc(deviceId),
                                modifier = Modifier.weight(1f)
                            ) { Text("Desligar") }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val next = (DemoCentral.acTemperatureFor(deviceId) - 1).coerceIn(17, 30)
                                    DemoCentral.sendTestAc(deviceId, true, next)
                                },
                                enabled = deviceId != null && DemoCentral.canControlAc(deviceId)
                            ) { Text("−") }
                            Text("${DemoCentral.acTemperatureFor(deviceId)} °C",
                                modifier = Modifier.weight(1f),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                fontWeight = FontWeight.Bold)
                            OutlinedButton(
                                onClick = {
                                    val next = (DemoCentral.acTemperatureFor(deviceId) + 1).coerceIn(17, 30)
                                    DemoCentral.sendTestAc(deviceId, true, next)
                                },
                                enabled = deviceId != null && DemoCentral.canControlAc(deviceId)
                            ) { Text("+") }
                        }
                        Text(DemoCentral.acStatusFor(deviceId), color = Muted, fontSize = 12.sp)
                        Text("Protocolo: ${DemoCentral.acProtocolFor(deviceId)}",
                            color = Muted, fontSize = 11.sp)
                    }
                }
            }
            item {
                PanelCard {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Sensor de presença", fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f))
                            StatusPill(
                                when (presence?.first) {
                                    true -> "PRESENÇA DETECTADA"
                                    false -> "SEM PRESENÇA"
                                    null -> "AGUARDANDO"
                                },
                                when (presence?.first) {
                                    true -> Ice
                                    false -> Muted
                                    null -> Amber
                                }
                            )
                        }
                        Text(presence?.second?.let { "Última alteração: ${timeOf(it)}" }
                            ?: "Nenhum estado de presença recebido.", color = Muted, fontSize = 12.sp)
                    }
                }
            }
            item {
                PanelCard {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Sinal do controle de ar", fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f))
                            StatusPill(if (signal == null) "AGUARDANDO IR" else "CAPTURADO",
                                if (signal == null) Amber else Ice)
                        }
                        if (signal == null) {
                            Text("Aponte o controle para o receptor. O protocolo decodificado aparecerá aqui.",
                                color = Muted, fontSize = 12.sp)
                        } else {
                            SelectionContainer {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    LinkRow("Protocolo", signal.protocol)
                                    LinkRow("Tamanho", "${signal.bits} bits")
                                    LinkRow("Repetição", if (signal.repeat) "Sim" else "Não")
                                    Text(if (signal.code.startsWith("0x")) "Valor" else "Estado (hex)",
                                        color = Muted, fontSize = 12.sp)
                                    Text(signal.code, color = Ice, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                                    Text("Recebido às ${timeOf(signal.receivedAt)}",
                                        color = Muted, fontSize = 11.sp)
                                }
                            }
                        }
                        signal?.replayProblem?.let {
                            Text(it, color = Amber, fontSize = 12.sp)
                        }
                        Text("Aponte o controle original, pressione um botão e grave o sinal recebido. Uma nova gravação substitui o sinal salvo deste dispositivo.",
                            color = Muted, fontSize = 12.sp)
                        Button(
                            onClick = { signal?.let { DemoCentral.learnLastIr(deviceId, it.receivedAt, DemoCentral.currentUserRole) } },
                            enabled = store.liveMode && signal != null && signal.replayProblem == null &&
                                DemoCentral.currentUserRole == "admin",
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Usar protocolo recebido") }
                        if (learnedIr != null) {
                            Text("Sinal gravado: ${learnedIr.protocol} · ${learnedIr.bits} bits",
                                color = Ice, fontSize = 12.sp)
                            SelectionContainer {
                                Text(learnedIr.code, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                            }
                            Text("Capturado às ${timeOf(learnedIr.receivedAt)} · salvo neste celular",
                                color = Muted, fontSize = 11.sp)
                        } else {
                            Text("Nenhum sinal gravado para este dispositivo.", color = Muted, fontSize = 12.sp)
                        }
                        Button(
                            onClick = { DemoCentral.sendLearnedIr(deviceId, DemoCentral.currentUserRole) },
                            enabled = DemoCentral.currentUserRole == "admin" && DemoCentral.canSendLearnedIr(deviceId),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (DemoCentral.learnedIrPending[deviceId] == true) "Enviando…" else "Enviar sinal gravado")
                        }
                        AcProtocolSetup(deviceId)
                        DemoCentral.learnedIrStatuses[deviceId]?.let {
                            Text(it, color = Muted, fontSize = 12.sp)
                        }
                    }
                }
            }
            item {
                PanelCard {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Relé", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            StatusPill(if (relayConfirmed) relay?.first ?: "SEM CONFIRMAÇÃO" else "ESTADO DESATUALIZADO",
                                when {
                                    !relayConfirmed -> Amber
                                    relay?.first == "HIGH" -> Ice
                                    relay?.first == "LOW" -> Muted
                                    else -> Amber
                                })
                        }
                        Button(
                            onClick = { DemoCentral.toggleTestRelay(deviceId) },
                            enabled = relayConfirmed,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (!relayConfirmed) "Aguardando confirmação do relé"
                                else if (relay?.first == "HIGH") "Alternar relé para LOW"
                                else "Alternar relé para HIGH")
                        }
                        if (!relayConfirmed) Text(
                            "Aguardando estado recente do relé e telemetria antes de permitir a alternância.",
                            color = Muted, fontSize = 12.sp)
                        if (DemoCentral.testCommandStatus.isNotEmpty()) {
                            Text(DemoCentral.testCommandStatus, color = Muted, fontSize = 12.sp)
                        }
                        if (relay != null) {
                            Text("Última confirmação: ${timeOf(relay.second)}",
                                color = Muted, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AcProtocolSetup(deviceId: String) {
    val protocols = DemoCentral.supportedAcProtocols[deviceId].orEmpty()
    val candidate = DemoCentral.acCandidateFor(deviceId)
    val learning = DemoCentral.learningIr[deviceId] == true
    val pending = DemoCentral.acRemotePending(deviceId)
    val ready = DemoCentral.store.liveMode && protocols.isNotEmpty() &&
        DemoCentral.canSendTestIr(deviceId) && DemoCentral.currentUserRole == "admin"
    var showSearch by remember(deviceId) { mutableStateOf(false) }
    var model by remember(deviceId, candidate?.protocol) { mutableStateOf((candidate?.model ?: 1).toString()) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HorizontalDivider()
        Text("Configurar protocolo do ar", fontWeight = FontWeight.Bold)
        Text(DemoCentral.store.acRemotes[deviceId]?.let { "Em uso no sistema: ${it.protocol} · modelo ${it.model}" }
            ?: "Aprenda com o controle original ou busque o protocolo que faz o ar responder.",
            color = Muted, fontSize = 12.sp)
        Button(onClick = { DemoCentral.beginIrLearning(deviceId, DemoCentral.currentUserRole) },
            enabled = ready && !learning && !pending, modifier = Modifier.fillMaxWidth()) {
            Text(if (learning) "Aguardando controle original…" else "Aprender com controle original")
        }
        OutlinedButton(onClick = { showSearch = !showSearch }, modifier = Modifier.fillMaxWidth()) {
            Text(if (showSearch) "Fechar busca" else "Buscar protocolo sem o controle")
        }
        if (protocols.isEmpty()) Text("Aguardando a lista de protocolos do ESP. Esta configuração exige o firmware atualizado.",
            color = Amber, fontSize = 12.sp)
        if (showSearch && candidate != null) {
            Text("${protocols.indexOf(candidate.protocol) + 1}/${protocols.size} · ${candidate.protocol}",
                color = Ice, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { DemoCentral.stepAcProtocol(deviceId, -1, DemoCentral.currentUserRole) },
                    enabled = ready && !pending, modifier = Modifier.weight(1f)) { Text("Anterior") }
                OutlinedButton(onClick = { DemoCentral.stepAcProtocol(deviceId, 1, DemoCentral.currentUserRole) },
                    enabled = ready && !pending, modifier = Modifier.weight(1f)) { Text("Próximo") }
            }
            OutlinedTextField(value = model, onValueChange = { model = it },
                label = { Text("Modelo do controle (-1 = padrão)") }, singleLine = true,
                modifier = Modifier.fillMaxWidth())
            Button(onClick = { model.toIntOrNull()?.let { DemoCentral.testAcProtocol(deviceId, it, DemoCentral.currentUserRole) } },
                enabled = ready && !pending && model.toIntOrNull()?.let { it in -1..255 } == true,
                modifier = Modifier.fillMaxWidth()) { Text(if (pending) "Aguardando emissão…" else "Testar: ligar a 25 °C") }
            Button(onClick = { DemoCentral.confirmAcProtocol(deviceId, candidate.protocol, candidate.model, DemoCentral.currentUserRole) },
                enabled = ready && !pending && DemoCentral.testedAcCandidates[deviceId] == candidate &&
                    model.toIntOrNull() == candidate.model,
                modifier = Modifier.fillMaxWidth()) { Text("O ar respondeu — usar este protocolo") }
        }
        Text("O protocolo salvo passa a ser usado pelos botões e automações existentes deste ambiente.",
            color = Muted, fontSize = 12.sp)
    }
}

@Composable
private fun TestMetricCard(
    label: String,
    value: String,
    unit: String,
    icon: ImageVector,
    modifier: Modifier = Modifier
) {
    PanelCard(modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, contentDescription = null, tint = Ice)
            Text(label, color = Muted, fontSize = 12.sp)
            Text("$value $unit", fontWeight = FontWeight.Bold, fontSize = 21.sp)
        }
    }
}

@Composable
private fun DemoBanner(store: DemoStore) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF20404A)).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(if (store.liveMode) "●  ESP32 / MQTT" else "●  MODO DEMO", color = Ice, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        Spacer(Modifier.weight(1f))
        Text(if (store.liveMode) store.selectedEnvironment?.let { "${environmentIcon(it.icon)} ${it.name}" } ?: "Aguardando ESP32" else "Dados fictícios", color = Muted, fontSize = 12.sp)
    }
}

@Composable
private fun PageTitle(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(title, fontSize = 27.sp, fontWeight = FontWeight.Bold)
        Text(subtitle, color = Muted, fontSize = 13.sp)
    }
}

@Composable
private fun SectionTitle(title: String, trailing: String? = null, onClick: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
        if (trailing != null && onClick != null) {
            Text(trailing, color = Ice, fontSize = 13.sp, modifier = Modifier.clickable(onClick = onClick))
        }
    }
}

@Composable
private fun PanelCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Card(modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = Panel)) {
        Box(Modifier.padding(18.dp)) { content() }
    }
}

@Composable
private fun StatusPill(text: String, color: Color) {
    Row(Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.13f))
        .padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(text, color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun MetricIcon(metric: Metric, tint: Color = Ice) {
    val icon = when (metric) {
        Metric.TEMPERATURE -> Icons.Outlined.Thermostat
        Metric.HUMIDITY -> Icons.Outlined.WaterDrop
    }
    Icon(icon, contentDescription = metric.label, tint = tint)
}

@Composable
private fun MetricTile(metric: Metric, value: Float?, hint: String) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = Panel)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MetricIcon(metric)
            Text(metric.label, color = Muted, fontSize = 12.sp)
            Text("${formatValue(value)} ${metric.unit}", fontWeight = FontWeight.Bold, fontSize = 21.sp)
            Text(hint, color = Muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun HomeScreen(store: DemoStore, modifier: Modifier,
                       onAlerts: () -> Unit, onHistory: () -> Unit, onEnvironments: () -> Unit) {
    val latest = store.latest
    if (DemoCentral.currentUserRole != "admin") {
        LazyColumn(modifier, contentPadding = PaddingValues(18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                PageTitle(store.selectedEnvironment?.name ?: "Sala",
                    "${DemoCentral.currentUserName} · ${store.selectedDeviceId ?: "selecione uma sala"}")
            }
            if (DemoCentral.can(DemoCentral.currentUserRole, "air")) {
                item { AirConditionerControls(store) }
            }
            if (store.selectedEnvironment != null &&
                DemoCentral.can(DemoCentral.currentUserRole, "door")) {
                item {
                    RoomDoorControl(store, canOperate = true)
                }
            }
            if (DemoCentral.can(DemoCentral.currentUserRole, "schedule")) {
                item { AcScheduleEditor(store) }
            }
        }
        return
    }
    LazyColumn(modifier, contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item { PageTitle("Sua central", "ESP32 → celular → acesso web") }
        if (store.currentEnvironments.isNotEmpty()) item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(store.currentEnvironments.values.filter { it.favorite }.sortedBy { it.name }, key = { it.deviceId }) { profile ->
                    FilterChip(selected = store.currentDeviceId == profile.deviceId,
                        onClick = { store.selectEnvironment(profile.deviceId) },
                        label = { Text("${environmentIcon(profile.icon)} ${profile.name}") })
                }
            }
        }
        item { SectionTitle("Ambiente em foco", "Gerenciar", onEnvironments) }
        item {
            PanelCard {
                Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("ESTADO DO AMBIENTE", color = Muted, fontSize = 11.sp,
                            fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        StatusPill(if (store.liveMode) (if (store.deviceOnline) "ONLINE" else "SEM SINAL")
                            else if (store.offlineDemo) "SEM SINAL" else if (store.simulationRunning) "SIMULANDO" else "PAUSADO",
                            if (store.liveMode && !store.deviceOnline || !store.liveMode && store.offlineDemo) Red else Ice)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(formatValue(latest.temperature), fontSize = 68.sp,
                            fontWeight = FontWeight.Light, lineHeight = 70.sp)
                        Text("°C", fontSize = 26.sp, color = Ice)
                    }
                    Text(if (store.liveMode) "Temperatura medida pelo ESP32" else "Temperatura ambiente simulada", color = Muted, fontSize = 13.sp)
                    TrendChart(store.visibleReadings.take(18).reversed().map { it.temperature }, Ice,
                        modifier = Modifier.fillMaxWidth().height(74.dp))
                    HorizontalDivider(color = Color(0xFF36515A))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (store.liveMode) "Última amostra recebida" else "Última amostra fictícia", color = Muted, fontSize = 12.sp,
                            modifier = Modifier.weight(1f))
                        Text(if (latest.time == 0L) "—" else timeOf(latest.time), fontSize = 12.sp)
                    }
                }
            }
        }
        item { SectionTitle("Leituras", "Histórico", onHistory) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) {
                    MetricTile(Metric.HUMIDITY, latest.humidity, store.selectedEnvironment?.let { "${it.humidityMin.toInt()}–${it.humidityMax.toInt()}%" } ?: "Limite ${store.humidityLimit.toInt()}%")
                }
            }
        }
        if (store.liveMode) {
            item { AirConditionerControls(store) }
            if (store.selectedEnvironment != null) item { RoomDoorControl(store, canOperate = true) }
        }
        item {
            PanelCard {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionTitle("Central e dispositivo")
                    LinkRow("ESP32 → celular", if (store.liveMode) (if (store.deviceOnline) "MQTT ativo" else "Aguardando sinal") else "Rede local simulada")
                    LinkRow("Acesso remoto", if (DemoCentral.active) "Web ativa no celular" else "Central parada")
                }
            }
        }
        item { SectionTitle("Eventos recentes", "Ver todos", onAlerts) }
        items(store.events.filter { if (store.liveMode) !it.simulated && it.deviceId == store.selectedDeviceId else it.simulated && it.deviceId == store.selectedDemoId }
            .take(2), key = { it.id }) { event -> EventCard(event, store, compact = true) }
        item { Text("A saída do relé depende da montagem e da polaridade do módulo. O protocolo IR é configurado na aba Testes.",
            color = Muted, fontSize = 11.sp) }
    }
}

@Composable
private fun AirConditionerControls(store: DemoStore) {
    var targetTemperature by remember { mutableStateOf(DemoCentral.testAcTemperature.toFloat()) }
    val deviceId = store.selectedDeviceId
    val relay = deviceId?.let(DemoCentral.testRelayStates::get)
    val relayConfirmed = deviceId?.let { DemoCentral.canToggleTestRelay(it) } == true
    val irAvailable = deviceId?.let { DemoCentral.canControlAc(it) } == true

    PanelCard {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            SectionTitle("Controle do ar-condicionado")
            if (DemoCentral.currentUserRole == "admin") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Saída manual do relé", color = Muted, modifier = Modifier.weight(1f))
                    StatusPill(
                        if (relayConfirmed) relay?.first ?: "AGUARDANDO" else "SEM ESTADO ATUAL",
                        if (relayConfirmed) {
                            if (relay?.first == "HIGH") Ice else Muted
                        } else Amber
                    )
                }
                Button(
                    onClick = { deviceId?.let { DemoCentral.toggleTestRelay(it) } },
                    enabled = relayConfirmed,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(when {
                        deviceId == null -> "Aguardando dispositivo"
                        !relayConfirmed -> "Aguardando confirmação do relé"
                        relay?.first == "HIGH" -> "Definir saída LOW"
                        else -> "Definir saída HIGH"
                    })
                }
                DemoCentral.testCommandStatus.takeIf { it.isNotBlank() }?.let {
                    Text(it, color = Muted, fontSize = 12.sp)
                }
            }

            HorizontalDivider(color = Color(0xFF36515A))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Temperatura desejada", color = Muted, modifier = Modifier.weight(1f))
                Text("${targetTemperature.toInt()} °C", color = Ice, fontWeight = FontWeight.Bold)
            }
            Slider(
                value = targetTemperature,
                onValueChange = { targetTemperature = it },
                valueRange = 17f..30f,
                steps = 12,
                enabled = irAvailable
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { deviceId?.let { DemoCentral.sendTestAc(it, true) } },
                    enabled = irAvailable,
                    modifier = Modifier.weight(1f)
                ) { Text("Ligar IR") }
                OutlinedButton(
                    onClick = { deviceId?.let { DemoCentral.sendTestAc(it, false) } },
                    enabled = irAvailable,
                    modifier = Modifier.weight(1f)
                ) { Text("Desligar IR") }
            }
            Button(
                onClick = { deviceId?.let { DemoCentral.sendTestAc(it, true, targetTemperature.toInt()) } },
                enabled = irAvailable,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Enviar ${targetTemperature.toInt()} °C por IR") }
            Text(DemoCentral.testAcStatus, color = Muted, fontSize = 12.sp)
            Text("Protocolo: ${DemoCentral.acProtocolFor(deviceId)}",
                color = Muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun RoomDoorControl(store: DemoStore, canOperate: Boolean) {
    val room = store.selectedEnvironment
    PanelCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionTitle("Acesso à sala")
            Text(if (room?.doorType != "other") "Porta elétrica · pulso no relé do ESP"
                else "Porta não elétrica · solicitação ao guarda staff atribuído",
                color = Muted, fontSize = 12.sp)
            Text("Responsável: ${room?.let { profile ->
                DemoCentral.webUsers?.users?.firstOrNull { it.id == profile.guardStaffId }?.name
            } ?: "não atribuído"}", color = Muted, fontSize = 12.sp)
            Text("Último estado: ${if (room?.doorState == "open") "ABERTA" else "FECHADA"}" +
                (if ((room?.doorStateAt ?: 0L) > 0L) " · ${dateOf(room?.doorStateAt ?: 0L)}" else " · estado inicial registrado"),
                fontWeight = FontWeight.SemiBold)
            val isOpen = room?.doorState == "open"
            val electric = room?.doorType != "other"
            val canClose = canOperate && (!electric ||
                DemoCentral.currentUserRole in setOf("staff", "admin"))
            if (canOperate && (!isOpen || canClose)) {
                Button(
                    onClick = {
                        room?.let {
                            runCatching {
                                if (isOpen) DemoCentral.closeRoomDoor(it.deviceId, DemoCentral.currentUserRole)
                                else DemoCentral.openRoomDoor(it.deviceId, DemoCentral.currentUserRole)
                            }.onFailure { error -> DemoCentral.doorStatus = error.message.orEmpty() }
                        }
                    },
                    enabled = store.liveMode && room != null &&
                        (isOpen || !electric || DemoCentral.mqttStatus.startsWith("Recebendo")),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(when {
                        isOpen && electric -> "Registrar porta fechada"
                        isOpen -> "Solicitar fechamento via WhatsApp"
                        !electric -> "Solicitar abertura via WhatsApp"
                        else -> "Abrir porta"
                    })
                }
            } else if (isOpen && electric && DemoCentral.currentUserRole == "professor") {
                Text("O staff registra o fechamento após fechar a porta presencialmente.",
                    color = Muted, fontSize = 12.sp)
            }
            Text(DemoCentral.doorStatus, color = Muted, fontSize = 12.sp)
            Text(if (electric) {
                "O fechamento físico é feito pelo staff; registrar fechada não aciona o relé. O estado é estimado."
            } else {
                "A abertura e o fechamento são solicitações por WhatsApp; o estado é estimado pelo envio, sem confirmação física."
            },
                color = Muted, fontSize = 11.sp)
            room?.let { DoorAccessLogSection(store, it.deviceId) }
        }
    }
}

@Composable
private fun DoorAccessLogSection(store: DemoStore, deviceId: String) {
    if (DemoCentral.currentUserRole !in setOf("admin", "staff")) return
    val entries = store.doorAccessLogs.filter { it.deviceId == deviceId }
    HorizontalDivider(color = Color(0xFF36515A))
    Text("Log de acesso (${entries.size})", color = Ice, fontWeight = FontWeight.SemiBold)
    if (entries.isEmpty()) {
        Text("Nenhuma ação de acesso registrada.", color = Muted, fontSize = 12.sp)
    } else {
        entries.take(20).forEach { entry ->
            val action = if (entry.action == "open") "Abrir" else "Fechar"
            val method = if (entry.method == "electric") "porta elétrica" else "WhatsApp"
            val role = when (entry.actorRole) {
                "admin" -> "admin"
                "professor" -> "professor"
                "staff" -> "staff"
                "student" -> "aluno"
                else -> entry.actorRole
            }
            val result = when (entry.status) {
                "pending" -> "Em andamento"
                "completed" -> "Concluído"
                "failed" -> "Falhou"
                "denied" -> "Negado"
                else -> entry.status
            }
            Text("${dateOf(entry.time)} · ${entry.actorName} ($role) · $action · $method",
                color = Muted, fontSize = 11.sp)
            Text("$result: ${entry.detail}",
                color = if (entry.status == "failed" || entry.status == "denied") Amber else Muted,
                fontSize = 11.sp)
        }
        if (entries.size > 20) Text("Exibindo os 20 registros mais recentes.", color = Muted, fontSize = 11.sp)
    }
}

@Composable
private fun AcScheduleEditor(store: DemoStore) {
    val roomId = store.selectedDeviceId
    var days by remember(roomId) { mutableStateOf(setOf(5)) }
    var start by remember(roomId) { mutableStateOf("16:00") }
    var end by remember(roomId) { mutableStateOf("18:00") }
    val dayNames = listOf("Seg", "Ter", "Qua", "Qui", "Sex", "Sáb")
    val schedules = store.acSchedules.filter { it.deviceId == roomId }
    PanelCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionTitle("Programação semanal do ar")
            Text("Sala", color = Muted, fontSize = 12.sp)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(store.environments.values.sortedBy { it.name }, key = { it.deviceId }) { room ->
                    FilterChip(room.deviceId == roomId, {
                        store.selectEnvironment(room.deviceId)
                    }, label = { Text(room.name) })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                dayNames.forEachIndexed { index, label ->
                    val day = index + 1
                    FilterChip(day in days, {
                        days = if (day in days) days - day else days + day
                    }, label = { Text(label) })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(start, { start = it }, label = { Text("Ligar") },
                    singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(end, { end = it }, label = { Text("Desligar") },
                    singleLine = true, modifier = Modifier.weight(1f))
            }
            Button(onClick = {
                runCatching {
                    DemoCentral.saveSchedule(AcSchedule(
                        System.currentTimeMillis().toString(36), roomId.orEmpty(), days, start, end
                    ), DemoCentral.currentUserRole)
                    DemoCentral.scheduleStatus = "Horário semanal salvo"
                }.onFailure { DemoCentral.scheduleStatus = it.message.orEmpty() }
            }, enabled = store.liveMode && roomId != null && days.isNotEmpty()) { Text("Adicionar horário") }
            schedules.forEach { schedule ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${schedule.days.sorted().joinToString { dayNames[it - 1] }} · ${schedule.start}–${schedule.end}",
                        modifier = Modifier.weight(1f), color = Muted, fontSize = 12.sp)
                    TextButton(onClick = { runCatching {
                        DemoCentral.removeSchedule(schedule.id, DemoCentral.currentUserRole)
                    }.onFailure { DemoCentral.scheduleStatus = it.message.orEmpty() } }) { Text("Remover") }
                }
            }
            Text(DemoCentral.scheduleStatus.ifBlank {
                store.scheduleMigrationNotice.ifBlank {
                    "Recorrente, não é alarme de uma vez; permanece até remover. Executa enquanto APK e central estiverem ativos."
                }
            }, color = Muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun LinkRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Text(value, fontSize = 12.sp, maxLines = 2)
    }
}

@Composable
private fun TrendChart(values: List<Float?>, tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val points = values.filterNotNull()
        if (points.size < 2) return@Canvas
        val min = points.minOrNull() ?: 0f
        val max = points.maxOrNull() ?: 1f
        val range = (max - min).coerceAtLeast(0.5f)
        val margin = 5.dp.toPx()
        val path = Path()
        points.forEachIndexed { index, value ->
            val x = size.width * index / (points.size - 1)
            val y = margin + (size.height - margin * 2) * (1 - (value - min) / range)
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawLine(tint.copy(alpha = 0.16f), Offset(0f, size.height - margin),
            Offset(size.width, size.height - margin), strokeWidth = 1.dp.toPx())
        drawPath(path, tint, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))
    }
}

private fun formatValue(value: Float?): String = value?.let { String.format(Locale("pt", "BR"), "%.1f", it) } ?: "—"
private fun timeOf(time: Long): String = SimpleDateFormat("HH:mm", Locale("pt", "BR")).format(Date(time))
private fun dateOf(time: Long): String = SimpleDateFormat("dd/MM  HH:mm", Locale("pt", "BR")).format(Date(time))

@Preview(showBackground = true, widthDp = 390, heightDp = 850)
@Composable
private fun HomePreview() { WinterholdApp() }

@Composable
private fun HistoryScreen(store: DemoStore, modifier: Modifier) {
    var selected by remember { mutableStateOf(Metric.TEMPERATURE) }
    val history = store.visibleReadings.toList()
    LazyColumn(modifier, contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { DemoBanner(store) }
        item { PageTitle("Histórico", if (store.liveMode) "${store.selectedEnvironment?.name ?: "ESP32"} · amostras persistidas" else "Amostras simuladas persistidas no celular") }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Metric.entries.forEach { metric ->
                    FilterChip(selected = selected == metric, onClick = { selected = metric },
                        label = { Text(metric.label, fontSize = 12.sp) })
                }
            }
        }
        item {
            PanelCard {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(selected.label, color = Muted, modifier = Modifier.weight(1f))
                        Text("${formatValue(store.latest.value(selected))} ${selected.unit}",
                            fontWeight = FontWeight.Bold, fontSize = 22.sp, color = Ice)
                    }
                    TrendChart(history.take(36).reversed().map { it.value(selected) }, Ice,
                        Modifier.fillMaxWidth().height(150.dp))
                    Row(Modifier.fillMaxWidth()) {
                        Text("Mais antigo", color = Muted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                        Text("Mais recente", color = Muted, fontSize = 11.sp)
                    }
                }
            }
        }
        item { SectionTitle("Amostras (${history.size} locais)") }
        items(history.take(30), key = { it.time }) { reading ->
            PanelCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MetricIcon(selected)
                    Spacer(Modifier.width(12.dp))
                    Text(dateOf(reading.time), color = Muted, fontSize = 13.sp,
                        modifier = Modifier.weight(1f))
                    Text("${formatValue(reading.value(selected))} ${selected.unit}",
                        fontWeight = FontWeight.SemiBold)
                }
            }
        }
        item { Text("O histórico local é mantido após fechar o aplicativo; máximo de 60 amostras por dispositivo.",
            color = Muted, fontSize = 11.sp) }
    }
}

@Composable
private fun EventCard(event: AlertEvent, store: DemoStore, compact: Boolean = false) {
    var showRoutes by remember { mutableStateOf(false) }
    val tint = when (event.severity) {
        Severity.CRITICAL -> Red
        Severity.WARNING -> Amber
        Severity.INFO -> Ice
    }
    PanelCard {
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (event.resolved) Icons.Outlined.CheckCircle else Icons.Outlined.Warning,
                    contentDescription = null, tint = tint, modifier = Modifier.size(21.dp))
                Spacer(Modifier.width(9.dp))
                Text(event.title, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                    maxLines = 2, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(6.dp))
                Text(timeOf(event.time), color = Muted, fontSize = 11.sp)
            }
            Text(event.detail, color = Muted, fontSize = 12.sp)
            event.deviceId?.let { id -> (if (event.simulated) store.demoEnvironments[id] else store.environments[id])?.let { environment ->
                Text("${environmentIcon(environment.icon)} ${environment.name} · $id", color = Ice, fontSize = 11.sp)
            } }
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusPill(if (event.resolved) "RESOLVIDO" else "ABERTO",
                    if (event.resolved) Ice else tint)
                Spacer(Modifier.weight(1f))
                if (!compact) {
                    TextButton(onClick = { showRoutes = true }) { Text("Ver entregas") }
                }
            }
            if (!compact && !event.resolved) {
                OutlinedButton(onClick = { store.resolveAlert(event.id) },
                    modifier = Modifier.fillMaxWidth()) { Text("Marcar resolvido") }
            }
        }
    }
    if (showRoutes) {
        val routes = store.routesFor(event)
        AlertDialog(
            onDismissRequest = { showRoutes = false },
            title = { Text("Entregas") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(if (event.simulated && !event.title.startsWith("Teste de ")) "Evento simulado: sem envio."
                        else "Tentativas por destinatário e canal:", color = Muted)
                    if (routes.isEmpty()) Text("Nenhum perfil ativo combina com este evento.")
                    routes.forEach { (contact, channels) ->
                        Text("${contact.name}: ${channels.joinToString { "${it.label} · ${DemoCentral.deliveryDestination(event.id, contact.id, it).orEmpty()} (${DemoCentral.deliveryStatus(event.id, contact.id, it) ?: "aguardando configuração"})" }}")
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showRoutes = false }) { Text("Fechar") } }
        )
    }
}

@Composable
private fun AlertsScreen(store: DemoStore, modifier: Modifier) {
    var filter by remember { mutableStateOf("Todos") }
    val filtered = store.events.filter { it.simulated != store.liveMode }.filter { when (filter) {
        "Abertos" -> !it.resolved
        "Resolvidos" -> it.resolved
        else -> true
    } }
    LazyColumn(modifier, contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(15.dp)) {
        item { PageTitle("Alertas", if (store.liveMode) "Ocorrências reais e estado das entregas" else "Eventos fictícios e testes de entrega") }
        if (!store.liveMode) item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Teste explícito: envia aos destinatários configurados para a variável. Confira os destinos antes de disparar.", color = Muted, fontSize = 12.sp)
                Metric.entries.forEach { metric -> OutlinedButton(onClick = {
                    DemoCentral.sendTest(store.simulateAlert(metric))
                }) { Text("Testar notificação · ${metric.label}") } }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Todos", "Abertos", "Resolvidos").forEach { value ->
                    FilterChip(selected = filter == value, onClick = { filter = value },
                        label = { Text(value) })
                }
            }
        }
        items(filtered, key = { it.id }) { event -> EventCard(event, store) }
        if (filtered.isEmpty()) item { Text("Nenhum evento neste filtro.", color = Muted) }
    }

}

@Composable
private fun PeopleScreen(store: DemoStore, modifier: Modifier) {
    var showAdd by remember { mutableStateOf(false) }
    LazyColumn(modifier, contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { PageTitle("Destinatários", "Endereços e filtros de entrega") }
        item {
            Button(onClick = { showAdd = true }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Adicionar destinatário")
            }
        }
        items(store.contacts, key = { it.id }) { contact -> ContactCard(contact, store) }

    }
    if (showAdd) {
        var name by remember { mutableStateOf("") }
        var role by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Novo destinatário") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it },
                        label = { Text("Nome do perfil") }, singleLine = true)
                    OutlinedTextField(value = role, onValueChange = { role = it },
                        label = { Text("Função") }, singleLine = true)
                    Text("O perfil inicia com todas as variáveis e canal SMS. Edite no cartão depois.",
                        color = Muted, fontSize = 12.sp)
                }
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    store.addContact(name, role)
                    showAdd = false
                }) { Text("Adicionar") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancelar") } }
        )
    }
}

@Composable
private fun ContactCard(contact: DemoContact, store: DemoStore) {
    var expanded by remember { mutableStateOf(false) }
    PanelCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(PanelLight),
                    contentAlignment = Alignment.Center) {
                    Text(contact.name.take(1).uppercase(), color = Ice, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(contact.name, fontWeight = FontWeight.Bold)
                    Text(contact.role, color = Muted, fontSize = 12.sp)
                }
                Switch(checked = contact.active,
                    onCheckedChange = { store.updateContact(contact.copy(active = it)) })
            }
            Text("${contact.metrics.joinToString { it.label }} · ${contact.channels.joinToString { it.label }}",
                color = Muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            TextButton(onClick = { expanded = !expanded }) {
                Text(if (expanded) "Recolher filtros" else "Editar filtros")
            }
            if (expanded) {
                HorizontalDivider()
                var phone by remember(contact.id, contact.phone) { mutableStateOf(contact.phone) }
                var email by remember(contact.id, contact.email) { mutableStateOf(contact.email) }
                var destinationError by remember { mutableStateOf("") }
                OutlinedTextField(phone, { phone = it }, label = { Text("Celular +55… (SMS / WhatsApp)") }, singleLine = true)
                OutlinedTextField(email, { email = it }, label = { Text("E-mail") }, singleLine = true)
                TextButton(onClick = { runCatching { store.updateContact(contact.copy(phone = phone.trim(), email = email.trim())) }.onSuccess { destinationError = "Salvo" }.onFailure { destinationError = it.message.orEmpty() } }) { Text("Salvar destinos") }
                if (destinationError.isNotEmpty()) Text(destinationError, color = Amber, fontSize = 12.sp)
                Text("VARIÁVEIS", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Metric.entries.forEach { metric ->
                    ToggleRow(metric.label, metric in contact.metrics) { enabled ->
                        store.updateContact(contact.copy(metrics = if (enabled) contact.metrics + metric
                            else contact.metrics - metric))
                    }
                }
                Text("CANAIS", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Channel.entries.forEach { channel ->
                    ToggleRow(channel.label, channel in contact.channels) { enabled ->
                        store.updateContact(contact.copy(channels = if (enabled) contact.channels + channel
                            else contact.channels - channel))
                    }
                }
            }
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChanged: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), fontSize = 13.sp)
        Switch(checked = checked, onCheckedChange = onChanged)
    }
}

@Composable
private fun EnvironmentsScreen(store: DemoStore, modifier: Modifier) {
    var editing by remember { mutableStateOf<EnvironmentProfile?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    LazyColumn(modifier, contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { PageTitle("Ambientes", if (store.liveMode) "Um ESP32 por ambiente · favoritos fixados no início" else "Cinco espaços fictícios · ajuste leituras e faixas") }
        if (store.liveMode && DemoCentral.currentUserRole == "admin") item { Button(onClick = { editing = null; showEditor = true }) {
            Icon(Icons.Outlined.Add, contentDescription = null); Spacer(Modifier.width(8.dp)); Text("Adicionar ambiente")
        } }
        if (!store.liveMode && DemoCentral.currentUserRole == "admin") item { DemoReadingEditor(store) }
        if (store.currentEnvironments.isEmpty()) item { Text("Nenhum ambiente ainda. Cadastre o DEVICE_ID do firmware ou aguarde a primeira leitura.", color = Muted) }
        items(store.currentEnvironments.values.sortedWith(compareByDescending<EnvironmentProfile> { it.favorite }.thenBy { it.name }), key = { it.deviceId }) { profile ->
            val guard = DemoCentral.webUsers?.users?.firstOrNull { it.id == profile.guardStaffId }
            val guardPhone = guard?.phone?.takeIf { DemoCentral.currentUserRole == "admin" && it.isNotBlank() }
            PanelCard { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(environmentIcon(profile.icon), fontSize = 26.sp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) { Text(profile.name, fontWeight = FontWeight.Bold); Text(profile.deviceId, color = Muted, fontSize = 12.sp) }
                    if (DemoCentral.currentUserRole == "admin") {
                        IconButton(onClick = { if (store.liveMode) store.saveEnvironment(profile.copy(favorite = !profile.favorite)) else store.saveDemoEnvironment(profile.copy(favorite = !profile.favorite)) }) {
                            Icon(Icons.Outlined.Star, contentDescription = if (profile.favorite) "Desafixar do início" else "Fixar no início",
                                tint = if (profile.favorite) Amber else Muted)
                        }
                    }
                }
                StatusPill(if (!store.liveMode) "DEMO" else if (store.lastSeen[profile.deviceId]?.let { store.now - it in 0..15_000L } == true) "ONLINE" else "SEM SINAL",
                    if (!store.liveMode || store.lastSeen[profile.deviceId]?.let { store.now - it in 0..15_000L } == true) Ice else Red)
                Text("${profile.temperatureMin.toInt()}–${profile.temperatureMax.toInt()} °C  ·  ${profile.humidityMin.toInt()}–${profile.humidityMax.toInt()}%", color = Muted, fontSize = 12.sp)
                if (DemoCentral.currentUserRole != "student") {
                    Text("${if (profile.doorType == "electric") "Porta elétrica" else "Porta não elétrica"} · responsável " +
                        (guard?.name ?: "não atribuído") +
                        (guardPhone?.let { " · WhatsApp $it" } ?: "") +
                        " · último estado ${if (profile.doorState == "open") "aberta" else "fechada"}",
                        color = Muted, fontSize = 12.sp)
                }
                Row {
                    TextButton(onClick = { store.selectEnvironment(profile.deviceId) }) { Text("Ver no início") }
                    if (DemoCentral.currentUserRole == "admin") {
                        TextButton(onClick = { editing = profile; showEditor = true }) { Text("Editar") }
                        if (store.liveMode && profile.isTestPoint) {
                            Text("Ponto de testes protegido", color = Amber, fontSize = 11.sp)
                        } else if (store.liveMode) {
                            TextButton(onClick = { store.removeEnvironment(profile.deviceId) }) {
                                Text("Remover", color = Red)
                            }
                        }
                    }
                }
                if (DemoCentral.currentUserRole == "admin") DoorAccessLogSection(store, profile.deviceId)
            } }
        }
    }
    if (showEditor) EnvironmentEditor(editing,
        DemoCentral.webUsers?.users?.filter {
            it.role == "staff" && it.active && it.phone.isNotBlank()
        }.orEmpty(),
        { showEditor = false }) { profile ->
        if (store.liveMode) store.saveEnvironment(profile) else store.saveDemoEnvironment(profile)
        store.selectEnvironment(profile.deviceId); showEditor = false
    }
}

@Composable
private fun DemoReadingEditor(store: DemoStore) {
    var temperature by remember(store.selectedDemoId) { mutableStateOf(store.latest.temperature?.toString() ?: "22") }
    var humidity by remember(store.selectedDemoId) { mutableStateOf(store.latest.humidity?.toString() ?: "50") }
    var feedback by remember { mutableStateOf("") }
    PanelCard { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Definir leitura · ${store.selectedEnvironment?.name}", fontWeight = FontWeight.Bold)
        OutlinedTextField(temperature, { temperature = it }, label = { Text("Temperatura °C") }, singleLine = true)
        OutlinedTextField(humidity, { humidity = it }, label = { Text("Umidade %") }, singleLine = true)
        Button(onClick = { runCatching { store.setDemoReading(store.selectedDemoId,
            temperature.replace(',', '.').toFloat(), humidity.replace(',', '.').toFloat()) }.onSuccess { feedback = "Leitura fictícia atualizada" }
            .onFailure { feedback = it.message.orEmpty() } }) { Text("Aplicar leitura") }
        if (feedback.isNotEmpty()) Text(feedback, color = Amber)
    } }
}

@Composable
private fun SettingsScreen(store: DemoStore, modifier: Modifier) {
    val context = LocalContext.current
    var smsGranted by remember { mutableStateOf(context.checkSelfPermission(Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED) }
    val smsPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { smsGranted = it }
    val deliverySettings = remember { DeliverySettings(context) }
    var host by remember { mutableStateOf(deliverySettings.smtpHost) }
    var user by remember { mutableStateOf(deliverySettings.smtpUser) }
    var from by remember { mutableStateOf(deliverySettings.smtpFrom) }
    var password by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var bridgeUrl by remember { mutableStateOf(deliverySettings.bridgeUrl) }
    var bridgeToken by remember { mutableStateOf("") }
    var bridgeMessage by remember { mutableStateOf("") }
    var newWebUser by remember { mutableStateOf("") }
    var webUserMessage by remember { mutableStateOf("") }
    var newWebLogin by remember { mutableStateOf("") }
    var newWebPassword by remember { mutableStateOf("") }
    var newWebPhone by remember { mutableStateOf("") }
    var newWebRole by remember { mutableStateOf("student") }
    var demoConfirmation by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { DemoCentral.refreshUrls() }
    LazyColumn(modifier, contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { PageTitle("Ajustes", "Integrações da central Android") }
        item { PanelCard { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionTitle("Web no celular")
            Text(DemoCentral.status, color = Ice)
            DemoCentral.urls.forEach { url -> SelectionContainer { Text(url, color = Amber) }
                TextButton(onClick = { (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                    .setPrimaryClip(ClipData.newPlainText("Winterhold web", url)) }) { Text("Copiar endereço") } }
            Text("HTTP na rede local; use VPN ou HTTPS no acesso externo.", color = Muted, fontSize = 12.sp)
            TextButton(onClick = { if (DemoCentral.active) CentralService.stop(context) else CentralService.start(context) }) {
                Text(if (DemoCentral.active) "Parar central" else "Retomar central") }
            TextButton(onClick = { CentralService.requestBatterySetup(context) }) { Text("Configurar bateria") }
        } } }
        item { PanelCard { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle("Usuários de acesso web")
            Text("Usuários e sessões são gerenciados somente neste APK. Use HTTPS na porta 8792.", color = Muted, fontSize = 12.sp)
            Text("Certificado SHA-256: ${WebTls.fingerprint}", color = Muted, fontSize = 11.sp)
            Text("Protótipo local em JSON. A conta admin/admin é fixa; não usar em produção.",
                color = Amber, fontSize = 12.sp)
            DemoCentral.webUsers?.users?.forEach { access ->
                var editName by remember(access.id) { mutableStateOf(access.name) }
                var editLogin by remember(access.id) { mutableStateOf(access.username) }
                var editRole by remember(access.id) { mutableStateOf(access.role) }
                var editPhone by remember(access.id) { mutableStateOf(access.phone) }
                var editPassword by remember(access.id) { mutableStateOf(access.password) }
                Text("${access.name} · ${access.username} · ${access.role} · ${if (access.active) "ativo" else "desativado"}")
                if (access.id != "prototype-admin") {
                    OutlinedTextField(editName, { editName = it }, label = { Text("Nome") }, singleLine = true)
                    OutlinedTextField(editLogin, { editLogin = it }, label = { Text("Login") }, singleLine = true)
                    OutlinedTextField(editPassword, { editPassword = it }, label = { Text("Senha de protótipo") }, singleLine = true,
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
                    OutlinedTextField(editPhone, { editPhone = it }, label = { Text("WhatsApp do staff (+55…)") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf("student", "professor", "staff").forEach { role ->
                            FilterChip(editRole == role, { editRole = role }, label = {
                                Text(when (role) { "student" -> "Aluno"; "professor" -> "Professor"; else -> "Staff" })
                            })
                        }
                    }
                    TextButton(onClick = { runCatching {
                        DemoCentral.webUsers?.edit(access.id, editName, editLogin, editRole, editPhone, editPassword)
                        webUserMessage = "Usuário salvo"
                    }.onFailure { webUserMessage = it.message.orEmpty() } }) { Text("Salvar usuário") }
                    Row {
                        TextButton(onClick = { DemoCentral.webUsers?.revoke(access.id); webUserMessage = "Sessões revogadas" }) { Text("Revogar sessões") }
                        TextButton(onClick = { runCatching { DemoCentral.webUsers?.setActive(access.id, !access.active) }
                            .onFailure { webUserMessage = it.message.orEmpty() } }) { Text(if (access.active) "Desativar" else "Ativar") }
                    }
                    TextButton(onClick = { runCatching { DemoCentral.webUsers?.delete(access.id) }
                        .onFailure { webUserMessage = it.message.orEmpty() } }) { Text("Excluir usuário") }
                } else {
                    Text("Administrador fixo · admin/admin · não pode ser removido", color = Muted)
                }
            }
            OutlinedTextField(newWebUser, { newWebUser = it }, label = { Text("Nome do novo usuário") }, singleLine = true)
            OutlinedTextField(newWebLogin, { newWebLogin = it }, label = { Text("Login do novo usuário") }, singleLine = true)
            OutlinedTextField(newWebPassword, { newWebPassword = it }, label = { Text("Senha") }, singleLine = true,
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
            OutlinedTextField(newWebPhone, { newWebPhone = it }, label = { Text("WhatsApp (obrigatório para staff)") }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("student", "professor", "staff").forEach { role ->
                    FilterChip(newWebRole == role, { newWebRole = role }, label = {
                        Text(when (role) { "student" -> "Aluno"; "professor" -> "Professor"; else -> "Staff" })
                    })
                }
            }
            TextButton(onClick = { runCatching { DemoCentral.webUsers?.add(
                newWebUser, newWebLogin, newWebPassword, newWebRole, newWebPhone)
                newWebUser = ""; newWebLogin = ""; newWebPassword = ""; newWebPhone = ""
                newWebRole = "student"; webUserMessage = "Usuário criado" }
                .onFailure { webUserMessage = it.message.orEmpty() } }) { Text("Adicionar usuário") }
            if (webUserMessage.isNotEmpty()) Text(webUserMessage, color = Amber)
        } } }
        item { PanelCard { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle("Modo demonstração")
            ToggleRow("Usar leituras fictícias", !store.liveMode) { enabled ->
                if (enabled) demoConfirmation = true else { store.liveMode = true; store.simulationRunning = false }
            }
            Text("Condições simuladas podem enviar SMS, e-mail e WhatsApp reais aos destinatários cadastrados.", color = Amber, fontSize = 12.sp)
            if (!store.liveMode) {
                ToggleRow("Atualização automática", store.simulationRunning) { store.simulationRunning = it }
                ToggleRow("Simular desconexão", store.offlineDemo) { if (it != store.offlineDemo) store.simulateDisconnection() }
            }
        } } }
        item { PanelCard { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle("ESP32 / MQTT")
            Text(DemoCentral.mqttStatus, color = Ice)
            Text("ESP com descoberta automática encontra esta central pelo Wi-Fi. IP manual é opcional · porta 1883 · usuário winterhold", color = Muted, fontSize = 12.sp)
            SelectionContainer { Text(DemoCentral.mqttSecret, color = Amber, fontSize = 12.sp) }
            TextButton(onClick = { (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                .setPrimaryClip(ClipData.newPlainText("Chave MQTT", DemoCentral.mqttSecret)) }) { Text("Copiar chave MQTT") }
        } } }
        item { PanelCard { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle("Canais de alerta")
            Channel.entries.forEach { channel -> ToggleRow(channel.label, channel in store.enabledChannels) { enabled ->
                if (enabled && channel !in store.enabledChannels) store.enabledChannels.add(channel)
                if (!enabled) store.enabledChannels.remove(channel)
            } }
            if (!smsGranted) OutlinedButton(onClick = { smsPermission.launch(Manifest.permission.SEND_SMS) }) {
                Text("Permitir envio de SMS neste aparelho")
            }
            Text("Configure os destinatários em Equipe. Violações e normalizações do demo enviam automaticamente mensagens reais marcadas SIMULADO.", color = Muted, fontSize = 12.sp)
        } } }
        item { PanelCard { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle("E-mail · SMTP TLS (465)")
            OutlinedTextField(host, { host = it }, label = { Text("Servidor SMTP") }, singleLine = true)
            OutlinedTextField(user, { user = it }, label = { Text("Usuário") }, singleLine = true)
            OutlinedTextField(from, { from = it }, label = { Text("E-mail do remetente") }, singleLine = true)
            OutlinedTextField(password, { password = it }, label = { Text("Senha / senha de aplicativo (deixe vazio para manter)") }, singleLine = true,
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
            Button(onClick = { runCatching {
                deliverySettings.smtpHost = host.trim(); deliverySettings.smtpUser = user.trim()
                deliverySettings.smtpFrom = from.trim(); if (password.isNotBlank()) deliverySettings.smtpPassword = password
            }.onSuccess { password = ""; message = "SMTP salvo no celular" }.onFailure { message = it.message.orEmpty() } }) { Text("Salvar SMTP") }
            if (message.isNotEmpty()) Text(message, color = Amber)
        } } }
        item { PanelCard { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle("WhatsApp · ponte Baileys")
            Text("O APK instala e mantém seu próprio Node/Baileys. A sessão fica no armazenamento privado do aplicativo.", color = Muted, fontSize = 12.sp)
            Text(EmbeddedBridge.status, color = Ice)
            BridgePairingPanel()
            OutlinedTextField(bridgeUrl, { bridgeUrl = it }, label = { Text("URL da ponte HTTPS") }, singleLine = true)
            OutlinedTextField(bridgeToken, { bridgeToken = it }, label = { Text("Chave da ponte (vazio mantém a atual)") }, singleLine = true,
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
            Button(onClick = { runCatching {
                deliverySettings.bridgeUrl = bridgeUrl.trim()
                if (bridgeToken.isNotBlank()) deliverySettings.bridgeToken = bridgeToken.trim()
            }.onSuccess { bridgeToken = ""; bridgeMessage = "Ponte salva no celular" }
                .onFailure { bridgeMessage = it.message.orEmpty() } }) { Text("Salvar WhatsApp") }
            if (bridgeMessage.isNotEmpty()) Text(bridgeMessage, color = Amber)
        } } }
        item { Text("Destinatários: abra Alertas → Equipe.", color = Muted, fontSize = 12.sp) }
    }
    if (demoConfirmation) AlertDialog(onDismissRequest = { demoConfirmation = false },
        title = { Text("Ativar demonstração?") },
        text = { Text("Leituras fictícias fora dos limites podem enviar SMS, e-mail e WhatsApp reais aos destinatários cadastrados. As mensagens serão identificadas como SIMULADO.") },
        confirmButton = { TextButton(onClick = { store.liveMode = false; store.simulationRunning = true; demoConfirmation = false }) { Text("Ativar e permitir alertas") } },
        dismissButton = { TextButton(onClick = { demoConfirmation = false }) { Text("Cancelar") } })
}

@Composable
private fun EnvironmentEditor(profile: EnvironmentProfile?, staffUsers: List<WebUser>, onDismiss: () -> Unit,
                              onSave: (EnvironmentProfile) -> Unit) {
    var id by remember(profile?.deviceId) { mutableStateOf(profile?.deviceId ?: "") }
    var name by remember(profile?.deviceId) { mutableStateOf(profile?.name ?: "") }
    var icon by remember(profile?.deviceId) { mutableStateOf(profile?.icon ?: "snow") }
    var temperatureMin by remember(profile?.deviceId) { mutableStateOf((profile?.temperatureMin ?: 18f).toString()) }
    var temperatureMax by remember(profile?.deviceId) { mutableStateOf((profile?.temperatureMax ?: 26f).toString()) }
    var humidityMin by remember(profile?.deviceId) { mutableStateOf((profile?.humidityMin ?: 30f).toString()) }
    var humidityMax by remember(profile?.deviceId) { mutableStateOf((profile?.humidityMax ?: 70f).toString()) }
    var doorType by remember(profile?.deviceId) { mutableStateOf(profile?.doorType ?: "electric") }
    var guardStaffId by remember(profile?.deviceId) { mutableStateOf(profile?.guardStaffId.orEmpty()) }
    var error by remember(profile?.deviceId) { mutableStateOf<String?>(null) }
    @Composable fun range(label: String, unit: String, minimum: String, onMinimum: (String) -> Unit,
                          maximum: String, onMaximum: (String) -> Unit) {
        Text("$label ($unit)", color = Muted, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(minimum, onMinimum, label = { Text("Mínimo") }, singleLine = true, modifier = Modifier.weight(1f))
            OutlinedTextField(maximum, onMaximum, label = { Text("Máximo") }, singleLine = true, modifier = Modifier.weight(1f))
        }
    }
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(if (profile == null) "Novo ambiente" else "Editar ambiente") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(id, { id = it }, label = { Text("DEVICE_ID do firmware") },
                    enabled = profile == null, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(name, { name = it }, label = { Text("Nome do ambiente") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Tipo de porta", color = Muted, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(doorType == "electric", { doorType = "electric" }, label = { Text("Elétrica · relé") })
                    FilterChip(doorType == "other", { doorType = "other" }, label = { Text("Comum · guarda") })
                }
                Text("Porteiro/guardinha responsável", color = Muted, fontSize = 12.sp)
                if (staffUsers.isEmpty()) Text("Cadastre primeiro um usuário staff ativo com contato WhatsApp.",
                    color = Amber, fontSize = 12.sp)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(staffUsers, key = { it.id }) { staff ->
                        FilterChip(guardStaffId == staff.id, { guardStaffId = staff.id },
                            label = { Text("${staff.name} · ${staff.phone}") })
                    }
                }
                Text("Ícone", color = Muted, fontSize = 12.sp)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(EnvironmentProfile.icons) { choice ->
                        FilterChip(selected = icon == choice, onClick = { icon = choice },
                            label = { Text(environmentIcon(choice)) })
                    }
                }
                range("Temperatura", "°C", temperatureMin, { temperatureMin = it }, temperatureMax, { temperatureMax = it })
                range("Umidade", "%", humidityMin, { humidityMin = it }, humidityMax, { humidityMax = it })
                error?.let { Text(it, color = Red, fontSize = 12.sp) }
            }
        },
        confirmButton = { TextButton(onClick = {
            fun number(value: String) = value.replace(',', '.').toFloatOrNull() ?: Float.NaN
            val result = runCatching {
                require(staffUsers.any {
                    it.id == guardStaffId && it.role == "staff" && it.active && it.phone.isNotBlank()
                }) {
                    "Selecione um usuário staff ativo com contato WhatsApp"
                }
                EnvironmentProfile(id, name.trim(), icon,
                    number(temperatureMin), number(temperatureMax), number(humidityMin),
                    number(humidityMax),
                    favorite = profile?.favorite ?: false,
                    isTestPoint = profile?.isTestPoint ?: (id == EnvironmentProfile.TEST_POINT_ID),
                    doorType = doorType, guardStaffId = guardStaffId,
                    doorState = profile?.doorState ?: "closed",
                    doorStateAt = profile?.doorStateAt ?: 0L).validated()
            }
            result.onSuccess { runCatching { onSave(it) }.onFailure { failure -> error = failure.message } }
                .onFailure { failure -> error = failure.message }
        }) { Text("Salvar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } })
}
