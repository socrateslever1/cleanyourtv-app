package tv.cleanyour.app

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.cleanyour.adb.session.AdbSessionManager
import tv.cleanyour.android.platform.PlainSocketFactory
import tv.cleanyour.core.discovery.DiscoveryEvent
import tv.cleanyour.core.discovery.DiscoverySource
import tv.cleanyour.core.discovery.FoundTv
import tv.cleanyour.core.model.Endpoint
import tv.cleanyour.core.model.RawShell
import tv.cleanyour.core.model.ShellLine
import tv.cleanyour.core.session.ExecSpec
import tv.cleanyour.core.session.OpenResult
import tv.cleanyour.core.session.RetryClass

/**
 * Safe Wear OS preview. The legacy TV prober and planner must never touch a watch.
 * This operation reads only fixed Android properties on an explicitly authorized
 * ADB-over-TCP connection; it cannot disable, uninstall or install anything.
 *
 * The classic ADB transport and modern wireless-debugging transport are separate.
 * Both paths verify the device type before reading diagnostics.
 */
internal object WearOsReadOnly {
    fun localIpv4(value: String): Boolean {
        val parts = value.trim().split(".")
        if (parts.size != 4 || parts.any { it.isEmpty() || it.length > 3 || it.any { ch -> ch !in '0'..'9' } || (it.length > 1 && it.startsWith('0')) }) return false
        val n = parts.map { it.toIntOrNull() ?: return false }
        if (n.any { it !in 0..255 }) return false
        return n[0] == 10 || (n[0] == 192 && n[1] == 168) ||
            (n[0] == 172 && n[1] in 16..31)
    }

    fun featureOfWatch(features: String): Boolean =
        features.lineSequence().any { it.trim() == "feature:android.hardware.type.watch" }

    enum class Kind { WATCH, OTHER, UNAVAILABLE }
    data class Inspection(val kind: Kind, val message: String, val inventory: WearInventorySnapshot? = null)
    data class Candidate(val host: String, val name: String?, val classic: Boolean, val tls: Boolean)

    // mDNS identifies the ADB transport, not the operating system. Only an authenticated
    // pm list features response can confirm a watch. Avoid obvious TV/Cast announcements.
    fun candidates(devices: Collection<FoundTv>): List<Candidate> = devices.asSequence()
        .filter { localIpv4(it.host) }
        .filter { DiscoverySource.ANDROID_TV_REMOTE !in it.sources && DiscoverySource.GOOGLE_CAST !in it.sources }
        .filter { it.sources.any { source ->
            source == DiscoverySource.ADB_MDNS || source == DiscoverySource.ADB_TLS_CONNECT ||
                source == DiscoverySource.ADB_TLS_PAIRING
        } }
        .map { Candidate(it.host, it.friendlyName ?: it.model, it.port5555Open == true,
            it.connectService != null || it.pairingService != null ||
                DiscoverySource.ADB_TLS_CONNECT in it.sources || DiscoverySource.ADB_TLS_PAIRING in it.sources) }
        .distinctBy { it.host }.sortedBy { it.host }.take(12).toList()

    @OptIn(RawShell::class)
    suspend fun inspect(graph: AppGraph, ip: String, prompt: Boolean, includeInventory: Boolean = false): Inspection = withContext(Dispatchers.IO) {
        if (!localIpv4(ip)) return@withContext Inspection(Kind.UNAVAILABLE, "Informe um endereço IPv4 privado válido na sua rede.")
        // Separate session manager: a watch inspection must not adopt or close a live TV session.
        val manager = AdbSessionManager(PlainSocketFactory(), graph.signer, clock = graph.clock, scope = graph.workScope)
        try {
            val endpoint = Endpoint.PlainTcp(ip.trim(), 5555)
            when (val found = if (prompt) manager.open(endpoint, null) {} else manager.openWithoutPrompt(endpoint)) {
                is OpenResult.Failed -> Inspection(Kind.UNAVAILABLE,
                    "Não foi possível verificar o dispositivo. Autorize a depuração ADB no relógio. " +
                        "Para depuração sem fio moderna, use o pareamento por código.")
                is OpenResult.Ok -> {
                    val session = found.session
                    val spec = ExecSpec(timeoutMs = 10_000L, idleTimeoutMs = 6_000L,
                        stdoutCap = 32 * 1024, retry = RetryClass.IDEMPOTENT_READ)
                    val features = session.exec(ShellLine("pm list features"), spec)
                    if (features.exit != 0 || features.truncated || features.stdout.isBlank())
                        return@withContext Inspection(Kind.UNAVAILABLE, "Não foi possível confirmar o tipo do dispositivo.")
                    if (!featureOfWatch(features.stdout))
                        return@withContext Inspection(Kind.OTHER, "O dispositivo não é um relógio Android. Nenhuma alteração efetuada.")
                    val model = session.exec(ShellLine("getprop ro.product.model"), spec).stdout.trim().take(100)
                    val os = session.exec(ShellLine("getprop ro.build.version.release"), spec).stdout.trim().take(40)
                    val storage = session.exec(ShellLine("df -k /data"), spec).stdout.trim().take(350)
                    val batteryInfo = session.exec(ShellLine("dumpsys battery"), spec)
                    val batteryLevel = if (batteryInfo.exit == 0 && !batteryInfo.truncated) {
                        Regex("""(?m)^\s*level:\s*(\d{1,3})\s*$""")
                            .find(batteryInfo.stdout)?.groupValues?.get(1)?.toIntOrNull()
                            ?.takeIf { it in 0..100 }
                    } else null
                    val ramInfo = session.exec(ShellLine("cat /proc/meminfo"), spec)
                    val availableRamKb = if (ramInfo.exit == 0 && !ramInfo.truncated) {
                        Regex("""(?m)^MemAvailable:\s+(\d+)\s+kB\b""")
                            .find(ramInfo.stdout)?.groupValues?.get(1)?.toLongOrNull()
                    } else null
                    val inventory = if (includeInventory) {
                        val inventorySpec = ExecSpec(timeoutMs = 15_000L, idleTimeoutMs = 6_000L,
                            stdoutCap = WearInventorySnapshot.MAX_BYTES, retry = RetryClass.IDEMPOTENT_READ)
                        val thirdParty = session.exec(ShellLine(WearInventorySnapshot.THIRD_PARTY_COMMAND), inventorySpec)
                        val system = session.exec(ShellLine(WearInventorySnapshot.SYSTEM_COMMAND), inventorySpec)
                        if (thirdParty.exit == 0 && system.exit == 0 && !thirdParty.truncated && !system.truncated)
                            WearInventorySnapshot.parse(thirdParty.stdout, system.stdout) else null
                    } else null
                    Inspection(Kind.WATCH, "Wear OS identificado: $model\nBase Android: $os\nArmazenamento (KB):\n$storage\n" +
                        "Bateria: " + (batteryLevel?.let { "$it%" } ?: "indisponível") + "\n" +
                        "RAM disponível: " + (availableRamKb?.let { "$it KiB" } ?: "indisponível") + "\n\n" +
                        "Diagnóstico somente leitura. Nenhum aplicativo ou serviço foi alterado.", inventory)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Inspection(Kind.UNAVAILABLE, "Não foi possível concluir o diagnóstico. Nenhuma alteração foi realizada.")
        } finally {
            withContext(NonCancellable) { manager.closeAll() }
        }
    }
}

@Composable
internal fun WearOsReadOnlyDialog(graph: AppGraph, onClose: () -> Unit) {
    var host by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<String?>(null) }
    var snapshot by remember { mutableStateOf<WearInventorySnapshot?>(null) }
    var busy by remember { mutableStateOf(false) }
    var devices by remember { mutableStateOf<Map<String, FoundTv>>(emptyMap()) }
    var checked by remember { mutableStateOf<Map<String, WearOsReadOnly.Inspection>>(emptyMap()) }
    var onWifi by remember { mutableStateOf(graph.discovery.network().value.onWifi) }
    var scan by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current.applicationContext
    var wirelessHost by remember { mutableStateOf("") }
    var pairingPort by remember { mutableStateOf("") }
    var connectionPort by remember { mutableStateOf("") }
    var pairingCode by remember { mutableStateOf("") }
    var pairedHost by remember { mutableStateOf<String?>(null) }
    val candidates = WearOsReadOnly.candidates(devices.values)
    LaunchedEffect(graph, scan) {
        devices = emptyMap()
        checked = emptyMap()
        snapshot = null
        graph.discovery.discover().collect { event ->
            when (event) {
                is DiscoveryEvent.Found -> devices = devices + (event.tv.host to event.tv)
                is DiscoveryEvent.Updated -> devices = devices + (event.tv.host to event.tv)
                is DiscoveryEvent.Lost -> {
                    devices = devices - event.host
                    checked = checked - event.host
                }
                is DiscoveryEvent.NetworkState -> {
                    onWifi = event.onWifi
                    if (!onWifi) {
                        devices = emptyMap()
                        checked = emptyMap()
                        snapshot = null
                    }
                }
            }
        }
    }
    // Verify trusted classic ADB endpoints sequentially; unknown keys never trigger an
    // authorization dialog. Explicit user action below can request authorization.
    LaunchedEffect(candidates, busy, onWifi, scan) {
        if (busy || !onWifi) return@LaunchedEffect
        for (candidate in candidates) {
            if (candidate.classic && candidate.host !in checked) {
                val inspection = WearOsReadOnly.inspect(graph, candidate.host, prompt = false)
                if (candidate.host in devices) checked = checked + (candidate.host to inspection)
            }
        }
    }

    // Ports are different: pairing endpoint is temporary; connect endpoint is the actual ADB server.
    fun selectWireless(address: String) {
        wirelessHost = address
        pairedHost = null
        snapshot = null
        pairingCode = ""
        pairingPort = devices[address]?.pairingService?.port?.toString().orEmpty()
        connectionPort = devices[address]?.connectService?.port?.toString().orEmpty()
        result = null
    }

    fun connectWireless(address: String, port: Int) {
        if (busy) return
        busy = true
        result = null
        snapshot = null
        scope.launch {
            try {
                val inspection = WearOsWireless.inspect(context, address, port, includeInventory = true)
                if (onWifi) snapshot = inspection.inventory
                if (address in devices) checked = checked + (address to inspection)
                result = inspection.message
            } finally { busy = false }
        }
    }

    // An already selected and successfully paired watch can connect as soon as mDNS
    // publishes its real connection endpoint. Never use the pairing port to connect.
    val announcedConnect = devices[wirelessHost]?.connectService?.port
    val announcedPair = devices[wirelessHost]?.pairingService?.port
    LaunchedEffect(wirelessHost, announcedPair, announcedConnect) {
        announcedPair?.let { pairingPort = it.toString() }
        announcedConnect?.let { connectionPort = it.toString() }
    }
    LaunchedEffect(pairedHost, announcedConnect, busy) {
        if (!busy && pairedHost == wirelessHost && announcedConnect != null &&
            WearOsWireless.port(announcedConnect.toString()) != null) {
            pairedHost = null
            connectWireless(wirelessHost, announcedConnect)
        }
    }

    fun pairWireless() {
        val address = wirelessHost.trim()
        val port = WearOsWireless.port(pairingPort) ?: return
        val code = pairingCode
        if (busy || !WearOsReadOnly.localIpv4(address) || !WearOsWireless.validCode(code)) return
        pairingCode = ""
        busy = true
        snapshot = null
        result = "Pareando o relógio…"
        scope.launch {
            try {
                if (WearOsWireless.pair(context, address, port, code)) {
                    pairedHost = address
                    result = "Pareamento concluído. Aguardando a porta de conexão. Se ela não aparecer, informe a porta exibida na tela principal da depuração sem fio."
                } else {
                    result = "Pareamento não concluído. Gere um novo código no relógio e confirme a porta de pareamento."
                }
            } finally { busy = false }
        }
    }

    fun inspect(address: String) {
        if (busy) return
        busy = true
        host = address
        result = null
        snapshot = null
        scope.launch {
            try {
                val inspection = WearOsReadOnly.inspect(graph, address, prompt = true, includeInventory = true)
                if (onWifi) snapshot = inspection.inventory
                if (address in devices) checked = checked + (address to inspection)
                result = if (address in candidates.map { it.host } && inspection.kind == WearOsReadOnly.Kind.WATCH) null else inspection.message
            } finally {
                busy = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text("Relógios Wear OS — diagnóstico seguro") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Ative a depuração ADB no relógio e conecte ambos à mesma rede Wi-Fi. A busca é automática; apenas dispositivos já autorizados são consultados sem confirmação.")
                if (!onWifi) Text("Conecte o celular à rede Wi-Fi do relógio.")
                else if (candidates.isEmpty()) Text("Procurando dispositivos ADB na rede…")
                val visible = candidates.filter { checked[it.host]?.kind != WearOsReadOnly.Kind.OTHER }
                for (candidate in visible) {
                    val inspection = checked[candidate.host]
                    if (inspection?.kind == WearOsReadOnly.Kind.WATCH) {
                        Text(inspection.message)
                        if (candidate.tls) TextButton(enabled = !busy, onClick = { selectWireless(candidate.host) }) { Text("Conectar e consultar aplicativos") }
                        else TextButton(enabled = !busy, onClick = { inspect(candidate.host) }) { Text("Consultar aplicativos") }
                    } else {
                        Text("${candidate.name ?: "Dispositivo ADB"} — ${candidate.host}")
                        when {
                            candidate.classic && inspection == null -> Text("Verificando o tipo do dispositivo…")
                            candidate.classic -> TextButton(enabled = !busy, onClick = { inspect(candidate.host) }) {
                                Text("Autorizar e identificar")
                            }
                            candidate.tls -> TextButton(enabled = !busy, onClick = { selectWireless(candidate.host) }) {
                                Text("Conectar por depuração sem fio")
                            }
                            else -> Text("Aguardando porta ADB 5555.")
                        }
                    }
                }
                TextButton(enabled = !busy, onClick = { scan++ }) { Text("Buscar novamente") }
                Text("No relógio, abra Opções do desenvolvedor > Depuração sem fio. Selecione o dispositivo encontrado acima ou informe o endereço manualmente.")
                Text("Conexão sem fio (Wear OS moderno)")
                OutlinedTextField(value = wirelessHost, onValueChange = {
                    wirelessHost = it.take(15); pairedHost = null; pairingCode = ""; snapshot = null
                    pairingPort = ""; connectionPort = ""
                }, label = { Text("IP do relógio") }, singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = pairingPort, onValueChange = { pairingPort = it.filter { ch -> ch in '0'..'9' }.take(5) },
                    label = { Text("Porta de pareamento") }, singleLine = true, enabled = !busy,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = pairingCode, onValueChange = { pairingCode = it.filter { ch -> ch in '0'..'9' }.take(6) },
                    label = { Text("Código de seis dígitos") }, singleLine = true, enabled = !busy,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), modifier = Modifier.fillMaxWidth())
                TextButton(enabled = !busy && WearOsReadOnly.localIpv4(wirelessHost) &&
                    WearOsWireless.port(pairingPort) != null && WearOsWireless.validCode(pairingCode),
                    onClick = { pairWireless() }) { Text("Parear relógio") }
                OutlinedTextField(value = connectionPort, onValueChange = { connectionPort = it.filter { ch -> ch in '0'..'9' }.take(5) },
                    label = { Text("Porta de conexão (tela principal do relógio)") }, singleLine = true, enabled = !busy,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                TextButton(enabled = !busy && WearOsReadOnly.localIpv4(wirelessHost) && WearOsWireless.port(connectionPort) != null,
                    onClick = { WearOsWireless.port(connectionPort)?.let { pairedHost = null; connectWireless(wirelessHost.trim(), it) } }) {
                    Text("Conectar relógio")
                }
                Text("Conexão clássica (alternativa TCP 5555)")
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it.take(15); snapshot = null },
                    label = { Text("IP do relógio") },
                    placeholder = { Text("192.168.1.50") },
                    singleLine = true,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth()
                )
                if (busy) Text("Aguardando autorização ou lendo dados do sistema…")
                result?.let { Text(it) }
                snapshot?.let { WearInventoryPanel(it) }
                Text("Protegidos: sensores, serviços de saúde, Bluetooth, pareamento, chamadas, notificações, SOS, pagamentos, relógio e atualizações. A limpeza de Wear OS permanece bloqueada nesta versão.")
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && WearOsReadOnly.localIpv4(host),
                onClick = { inspect(host.trim()) }) { Text("Diagnosticar") }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onClose) { Text("Fechar") }
        }
    )
}
