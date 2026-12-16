package br.eng.thsouza.winterhold

import android.app.ActivityManager
import android.content.Context
import android.os.BatteryManager
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.ObserverHandle
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Collections
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

// O estado compartilhado alimenta Compose e a interface web embutida.
object DemoCentral {
    const val PORT = 8790
    val store = DemoStore()
    private val main = Handler(Looper.getMainLooper())
    private var server: DemoHttpServer? = null
    private var mqtt: MqttIngress? = null
    private val mqttCommandExecutor = Executors.newSingleThreadExecutor()
    val testPresence = mutableStateMapOf<String, Pair<Boolean, Long>>()
    internal val testIrSignals = mutableStateMapOf<String, IrSignal>()
    internal val learnedIrStatuses = mutableStateMapOf<String, String>()
    internal val learnedIrPending = mutableStateMapOf<String, Boolean>()
    internal val supportedAcProtocols = mutableStateMapOf<String, List<String>>()
    internal val acCandidates = mutableStateMapOf<String, AcRemoteProfile>()
    internal val testedAcCandidates = mutableStateMapOf<String, AcRemoteProfile>()
    internal val learningIr = mutableStateMapOf<String, Boolean>()
    private val irLearningSessions = mutableMapOf<String, String>()
    private data class AcRequest(val id: String, val profile: AcRemoteProfile, val setup: Boolean)
    private val pendingAcRequests = mutableStateMapOf<String, AcRequest>()
    val testRelayStates = mutableStateMapOf<String, Pair<String, Long>>()
    private val relayStateRequiredAfter = mutableStateMapOf<String, Long>()
    var testCommandStatus by mutableStateOf("")
        private set
    var testCommandPending by mutableStateOf(false)
        private set
    private var relayCommandSequence = 0
    private var expectedRelayState: Pair<String, String>? = null
    private val activeAcSchedules = mutableSetOf<String>()
    private var scheduledRooms = emptySet<String>()
    private var activeScheduleKeys = emptySet<String>()
    private val acPresenceGuard = AcPresenceGuard()
    private val doorPulses = mutableSetOf<String>()
    private var localLoginToken: String? = null
    var currentUserId by mutableStateOf("")
        private set
    var currentUserRole by mutableStateOf("")
        private set
    var currentUserName by mutableStateOf("")
        private set
    var currentLoginError by mutableStateOf("")
        private set
    private val acPowers = mutableStateMapOf<String, Boolean>()
    private val acTemperatures = mutableStateMapOf<String, Int>()
    private val acStatuses = mutableStateMapOf<String, String>()
    fun acPowerFor(id: String?): Boolean = acPowers[id] ?: store.acRemotes[id]?.power ?: false
    fun acTemperatureFor(id: String?): Int = acTemperatures[id] ?: store.acRemotes[id]?.temperature ?: 25
    fun acProtocolFor(id: String?): String = store.acRemotes[id]?.protocol ?: "COOLIX"
    fun acStatusFor(id: String?): String = acStatuses[id] ?: "Ar-condicionado aguardando comando"
    val testAcPower: Boolean get() = acPowerFor(store.selectedDeviceId)
    val testAcTemperature: Int get() = acTemperatureFor(store.selectedDeviceId)
    val testAcStatus: String get() = acStatusFor(store.selectedDeviceId)
    var doorStatus by mutableStateOf("")
        internal set
    var scheduleStatus by mutableStateOf("")
        internal set
    var mqttStatus by mutableStateOf("MQTT aguardando inicialização")
        private set
    var mqttSecret by mutableStateOf("")
        private set
    internal var webUsers: WebAccessUsers? = null
        private set
    private var persistence: DemoPersistence? = null
    private var delivery: AlertDelivery? = null
    fun deliveryDestination(eventId: String, contactId: String, channel: Channel): String? = delivery?.destination(eventId, contactId, channel)
    fun deliveryStatus(eventId: String, contactId: String, channel: Channel): String? =
        delivery?.status(eventId, contactId, channel)
    private var observer: ObserverHandle? = null
    private var lastSaved: String? = null
    var persistenceStatus by mutableStateOf("Carregando dados locais")
        private set
    var active by mutableStateOf(false)
        private set
    var status by mutableStateOf("Aguardando inicialização")
        private set
    var urls by mutableStateOf(emptyList<String>())
        private set

    private val saveChanges = Runnable {
        Snapshot.sendApplyNotifications()
        dispatchPending()
        save()
    }
    private val advance = object : Runnable {
        override fun run() {
            store.advance()
            store.heartbeat()
            runAcSchedules()
            delivery?.dispatch(store, store.events)
            refreshUrls()
            save()
            main.postDelayed(this, 5_000)
        }
    }

    fun loginLocal(username: String, password: String): Boolean {
        val (code, token) = webUsers?.login(username, password, "android-app") ?: (503 to null)
        if (code != 200 || token == null) {
            currentLoginError = "Usuário ou senha inválidos."
            return false
        }
        localLoginToken = token
        currentUserId = webUsers?.userForSession(token)?.id.orEmpty()
        currentUserRole = webUsers?.roleForSession(token).orEmpty()
        currentUserName = webUsers?.userForSession(token)?.name.orEmpty()
        currentLoginError = ""
        return true
    }

    fun logoutLocal() {
        localLoginToken?.let { webUsers?.logout(it) }
        localLoginToken = null
        currentUserId = ""
        currentUserRole = ""
        currentUserName = ""
    }

    fun can(role: String, capability: String): Boolean = when (role) {
        "admin" -> true
        "student" -> capability == "air"
        "professor" -> capability in setOf("air", "schedule", "door")
        "staff" -> capability in setOf("air", "door")
        else -> false
    }

    fun openRoomDoor(
        deviceId: String,
        role: String,
        actorId: String = currentUserId,
        actorName: String = currentUserName
    ) {
        require(can(role, "door")) { "Seu perfil não pode abrir salas" }
        require(store.liveMode) { "Abertura de sala disponível somente em modo real" }
        val room = store.environments[deviceId] ?: throw IllegalArgumentException("Sala desconhecida")
        if (room.doorType == "electric") {
            require(deviceId !in doorPulses) { "Aguarde o fim do pulso da porta" }
            val logId = addDoorAccessLog(room, role, actorId, actorName, "open", "electric",
                "pending", "Comando de abertura elétrica em andamento.")
            try {
                val broker = mqtt ?: throw IllegalArgumentException("MQTT indisponível")
                require(mqttStatus.startsWith("Recebendo")) { "MQTT indisponível" }
                val topic = "winterhold/$deviceId/rele/set"
                require(broker.publish(topic, "HIGH".toByteArray()) > 0) { "ESP não está inscrito em $topic" }
                require(recordRoomDoorState(deviceId, "open")) { "Sala desconhecida" }
                doorStatus = "Comando enviado; estado estimado como aberta para ${room.name}"
                updateDoorAccessLog(logId, "pending", "Comando HIGH enviado; aguardando o fim do pulso elétrico.")
                doorPulses += deviceId
                main.postDelayed({
                    doorPulses -= deviceId
                    val activeBroker = mqtt
                    if (activeBroker == null) {
                        val detail = "Comando HIGH enviado, mas não foi possível enviar LOW: MQTT indisponível"
                        doorStatus = "Falha ao enviar LOW para ${room.name}: MQTT indisponível"
                        updateDoorAccessLog(logId, "failed", detail)
                    } else {
                        try {
                            if (activeBroker.publish(topic, "LOW".toByteArray()) == 0) {
                                val detail = "Comando HIGH enviado, mas o ESP não recebeu LOW para encerrar o pulso."
                                doorStatus = "Falha ao enviar LOW para ${room.name}: ESP não está inscrito"
                                updateDoorAccessLog(logId, "failed", detail)
                            } else {
                                updateDoorAccessLog(logId, "completed",
                                    "Pulso HIGH/LOW enviado; estado estimado como aberta.")
                            }
                        } catch (error: IllegalArgumentException) {
                            doorStatus = "Falha ao enviar LOW para ${room.name}: ${error.message}"
                            updateDoorAccessLog(logId, "failed",
                                "Comando HIGH enviado, mas falhou ao encerrar o pulso: ${error.message ?: "erro MQTT"}.")
                        }
                    }
                }, 1_000)
            } catch (error: IllegalArgumentException) {
                updateDoorAccessLog(logId, "failed", error.message ?: "Falha ao enviar comando de abertura.")
                throw error
            }
        } else {
            val logId = addDoorAccessLog(room, role, actorId, actorName, "open", "whatsapp",
                "pending", "Solicitação de abertura ao staff.")
            try {
                val guard = webUsers?.users?.firstOrNull {
                    it.id == room.guardStaffId && it.role == "staff" && it.active
                } ?: throw IllegalArgumentException("Guarda staff da sala não está disponível")
                val phone = guard.phone.takeIf { it.isNotBlank() }
                    ?: throw IllegalArgumentException("Cadastre telefone no usuário staff atribuído à sala")
                val notifier = delivery ?: throw IllegalArgumentException("Central de WhatsApp indisponível")
                doorStatus = "Enviando solicitação ao guarda ${guard.name}"
                notifier.requestRoomOpening(phone, room.name) { result ->
                    main.post {
                        result.fold(
                            {
                                if (recordRoomDoorState(deviceId, "open")) {
                                    updateDoorAccessLog(logId, "completed",
                                        "Solicitação de abertura enviada ao staff ${guard.name}; estado estimado como aberta.")
                                    doorStatus = "Pedido enviado ao guarda ${guard.name}; estado estimado como aberta"
                                } else {
                                    updateDoorAccessLog(logId, "failed", "A sala foi removida antes da confirmação do envio.")
                                    doorStatus = "Pedido enviado ao guarda ${guard.name}, mas a sala foi removida"
                                }
                            },
                            {
                                val message = it.message ?: "WhatsApp indisponível"
                                updateDoorAccessLog(logId, "failed", "Falha ao avisar o staff: $message")
                                doorStatus = "Falha ao avisar o guarda: $message"
                            }
                        )
                    }
                }
            } catch (error: IllegalArgumentException) {
                updateDoorAccessLog(logId, "failed", error.message ?: "Falha ao solicitar abertura.")
                throw error
            } catch (error: java.util.concurrent.RejectedExecutionException) {
                updateDoorAccessLog(logId, "failed", "Central de mensagens indisponível: ${error.message ?: "fila encerrada"}.")
                throw IllegalArgumentException("Central de mensagens indisponível", error)
            }
        }
    }

    fun closeRoomDoor(
        deviceId: String,
        role: String,
        actorId: String = currentUserId,
        actorName: String = currentUserName
    ) {
        require(can(role, "door")) { "Seu perfil não pode fechar salas" }
        require(store.liveMode) { "Ação disponível somente em modo real" }
        val room = store.environments[deviceId] ?: throw IllegalArgumentException("Sala desconhecida")
        if (room.doorType == "electric") {
            if (role != "staff" && role != "admin") {
                val message = "Somente staff pode registrar o fechamento da porta elétrica"
                addDoorAccessLog(room, role, actorId, actorName, "close", "electric",
                    "denied", message)
                throw IllegalArgumentException(message)
            }
            val logId = addDoorAccessLog(room, role, actorId, actorName, "close", "electric",
                "pending", "Registro do fechamento físico em andamento; nenhum comando de relé será enviado.")
            try {
                require(recordRoomDoorState(deviceId, "closed")) { "Sala desconhecida" }
                updateDoorAccessLog(logId, "completed",
                    "Fechamento físico registrado; nenhum comando de relé foi enviado.")
                doorStatus = if (role == "staff") {
                    "Fechamento físico registrado pelo staff"
                } else {
                    "Fechamento registrado pelo admin"
                }
            } catch (error: IllegalArgumentException) {
                updateDoorAccessLog(logId, "failed", error.message ?: "Falha ao registrar fechamento.")
                throw error
            }
            return
        }

        val logId = addDoorAccessLog(room, role, actorId, actorName, "close", "whatsapp",
            "pending", "Solicitação de fechamento ao staff.")
        try {
            val guard = webUsers?.users?.firstOrNull {
                it.id == room.guardStaffId && it.role == "staff" && it.active
            } ?: throw IllegalArgumentException("Guarda staff da sala não está disponível")
            val phone = guard.phone.takeIf { it.isNotBlank() }
                ?: throw IllegalArgumentException("Cadastre telefone no usuário staff atribuído à sala")
            val notifier = delivery ?: throw IllegalArgumentException("Central de WhatsApp indisponível")
            doorStatus = "Enviando solicitação de fechamento ao guarda ${guard.name}"
            notifier.requestRoomClosing(phone, room.name) { result ->
                main.post {
                    result.fold(
                        {
                            if (recordRoomDoorState(deviceId, "closed")) {
                                updateDoorAccessLog(logId, "completed",
                                    "Solicitação de fechamento enviada ao staff ${guard.name}; estado estimado como fechada.")
                                doorStatus = "Pedido de fechamento enviado ao guarda ${guard.name}; estado estimado como fechada"
                            } else {
                                updateDoorAccessLog(logId, "failed", "A sala foi removida antes da confirmação do envio.")
                                doorStatus = "Pedido enviado ao guarda ${guard.name}, mas a sala foi removida"
                            }
                        },
                        {
                            val message = it.message ?: "WhatsApp indisponível"
                            updateDoorAccessLog(logId, "failed", "Falha ao pedir fechamento ao staff: $message")
                            doorStatus = "Falha ao pedir fechamento ao guarda: $message"
                        }
                    )
                }
            }
        } catch (error: IllegalArgumentException) {
            updateDoorAccessLog(logId, "failed", error.message ?: "Falha ao solicitar fechamento.")
            throw error
        } catch (error: java.util.concurrent.RejectedExecutionException) {
            updateDoorAccessLog(logId, "failed", "Central de mensagens indisponível: ${error.message ?: "fila encerrada"}.")
            throw IllegalArgumentException("Central de mensagens indisponível", error)
        }
    }

    private fun addDoorAccessLog(
        room: EnvironmentProfile,
        role: String,
        actorId: String,
        actorName: String,
        action: String,
        method: String,
        status: String,
        detail: String
    ): String {
        val entry = DoorAccessLogEntry(
            deviceId = room.deviceId,
            roomName = room.name,
            time = System.currentTimeMillis(),
            actorId = actorId,
            actorName = actorName,
            actorRole = role,
            action = action,
            method = method,
            status = status,
            detail = detail.take(240)
        )
        store.addDoorAccessLog(entry)
        save()
        return entry.id
    }

    private fun updateDoorAccessLog(id: String, status: String, detail: String) {
        store.updateDoorAccessLog(id, status, detail.take(240))
        save()
    }

    private fun recordRoomDoorState(deviceId: String, state: String): Boolean {
        val room = store.environments[deviceId] ?: return false
        store.saveEnvironment(room.copy(doorState = state, doorStateAt = System.currentTimeMillis()))
        save()
        return true
    }

    fun saveSchedule(schedule: AcSchedule, role: String) {
        require(can(role, "schedule")) { "Seu perfil não pode agendar o ar-condicionado" }
        store.saveSchedule(schedule)
    }

    fun removeSchedule(id: String, role: String) {
        require(can(role, "schedule")) { "Seu perfil não pode remover horários" }
        val schedule = store.acSchedules.firstOrNull { it.id == id }
            ?: throw IllegalArgumentException("Horário desconhecido")
        if (id in activeAcSchedules) {
            val anotherActiveScheduleForRoom = store.acSchedules.any {
                it.id != id && it.id in activeAcSchedules && it.deviceId == schedule.deviceId
            }
            if (!anotherActiveScheduleForRoom) {
                sendTestAc(schedule.deviceId, false)
                scheduledRooms = scheduledRooms - schedule.deviceId
            }
            activeAcSchedules.remove(id)
        }
        store.removeSchedule(id)
    }

    internal fun runAcSchedules(calendar: java.util.Calendar = java.util.Calendar.getInstance()) {
        if (!store.liveMode || !mqttStatus.startsWith("Recebendo")) return
        val weekday = (calendar.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7 + 1
        val minute = calendar.get(java.util.Calendar.HOUR_OF_DAY) * 60 +
            calendar.get(java.util.Calendar.MINUTE)
        val activeSchedules = store.activeSchedulesAt(weekday, minute)
        val activeNow = activeSchedules.map { it.id }.toSet()
        val previouslyActiveRooms = scheduledRooms
        val activeRooms = activeSchedules.map { it.deviceId }.toSet()
        val scheduleKeys = activeSchedules.map { "${calendar.get(java.util.Calendar.YEAR)}:${calendar.get(java.util.Calendar.DAY_OF_YEAR)}:${it.id}:${it.deviceId}:${it.start}:${it.end}" }.toSet()
        val restartedRooms = activeSchedules.filter { schedule ->
            scheduleKeys.any { it.endsWith(":${schedule.id}:${schedule.deviceId}:${schedule.start}:${schedule.end}") && it !in activeScheduleKeys }
        }.map { it.deviceId }.toSet()
        ((activeRooms - previouslyActiveRooms) + restartedRooms).forEach { deviceId ->
            val schedule = activeSchedules.first { it.deviceId == deviceId }
            sendTestAc(deviceId, true)
            scheduleStatus = "$deviceId: ar ligado às ${schedule.start}"
        }
        (previouslyActiveRooms - activeRooms).forEach { deviceId ->
            val schedule = store.acSchedules.firstOrNull {
                it.id in activeAcSchedules && it.deviceId == deviceId
            }
            sendTestAc(deviceId, false)
            if (schedule != null) scheduleStatus = "$deviceId: ar desligado às ${schedule.end}"
        }
        activeAcSchedules.clear()
        activeAcSchedules.addAll(activeNow)
        scheduledRooms = activeRooms
        activeScheduleKeys = scheduleKeys
        // Adjacent schedules start a fresh presence window, even in the same room.
        acPresenceGuard.resetRooms(restartedRooms)
        acPresenceGuard.updateActiveRooms(activeRooms, System.currentTimeMillis(), testPresence.toMap())
            .forEach { deviceId ->
                sendTestAc(deviceId, false)
                scheduleStatus = "$deviceId: sem movimento por 5 minutos; ar desligado"
            }
    }

    fun prepare(context: Context) {
        if (persistence != null) return
        persistence = DemoPersistence(context.applicationContext).also {
            persistenceStatus = it.restore(store)
        }
        delivery = AlertDelivery(context.applicationContext).also { it.prime(store) }
        val preferences = context.applicationContext.getSharedPreferences("mqtt", Context.MODE_PRIVATE)
        mqttSecret = preferences.getString("secret", null) ?: ByteArray(18).also {
            SecureRandom().nextBytes(it)
        }.joinToString("") { "%02x".format(it) }.also {
            preferences.edit().putString("secret", it).commit()
        }
        webUsers = WebAccessUsers(context.applicationContext)
        EmbeddedBridge.prepare(context.applicationContext)
        // Persistence belongs to the app state, even when the user stops the web service.
        observer = Snapshot.registerGlobalWriteObserver {
            main.removeCallbacks(saveChanges)
            main.post(saveChanges)
        }
        save()
    }

    fun save() {
        val json = store.savedJson()
        if (json == lastSaved) return
        lastSaved = json
        persistence?.save(json) {
            main.post {
                lastSaved = null
                persistenceStatus = "Não foi possível salvar os dados locais"
            }
        }
    }
    fun dispatchPending() { delivery?.dispatch(store, store.events) }
    fun sendTest(event: AlertEvent) { delivery?.dispatchTest(store, event) }

    fun canToggleTestRelay(deviceId: String): Boolean {
        val now = System.currentTimeMillis()
        val relayAt = testRelayStates[deviceId]?.second ?: return false
        val telemetryAt = store.lastSeen[deviceId] ?: return false
        return mqttStatus.startsWith("Recebendo") &&
            !testCommandPending &&
            (relayStateRequiredAfter[deviceId]?.let { relayAt >= it } ?: true) &&
            now - relayAt in 0..15_000L &&
            now - telemetryAt in 0..15_000L
    }

    fun canSendTestIr(deviceId: String): Boolean =
        mqttStatus.startsWith("Recebendo") &&
            store.liveMode &&
            deviceId.matches(Regex("[A-Za-z0-9_-]{1,40}"))

    fun canControlAc(deviceId: String): Boolean = canSendTestIr(deviceId) &&
        deviceId !in pendingAcRequests && (store.acRemotes[deviceId]?.let {
            it.protocol in supportedAcProtocols[deviceId].orEmpty()
        } ?: true)

    internal fun recordTestIrSignal(signal: IrSignal) {
        // A held button may emit only a repeat frame; keep the preceding full command.
        if (!signal.repeat || testIrSignals[signal.deviceId] == null ||
            testIrSignals[signal.deviceId]?.replayProblem != null)
            testIrSignals[signal.deviceId] = signal
        if (learningIr[signal.deviceId] == true && !signal.repeat && signal.replayProblem == null) {
            learningIr[signal.deviceId] = false
            learnLastIr(signal.deviceId, signal.receivedAt, "admin")
        }
    }

    internal fun beginIrLearning(deviceId: String, role: String): Boolean = runCatching {
        require(role == "admin" && canSendTestIr(deviceId)) { "Aprendizado exige admin, modo real e MQTT ativo" }
        require(!supportedAcProtocols[deviceId].isNullOrEmpty()) { "Atualize/conecte o firmware para anunciar os protocolos de ar suportados" }
        learningIr[deviceId] = true
        val session = UUID.randomUUID().toString()
        irLearningSessions[deviceId] = session
        learnedIrStatuses[deviceId] = "Aguardando o controle original. Pressione um botão em até 30 segundos."
        main.postDelayed({
            if (learningIr[deviceId] == true && irLearningSessions[deviceId] == session) {
                learningIr[deviceId] = false
                learnedIrStatuses[deviceId] = "Nenhum comando completo recebido. Tente aprender novamente."
            }
        }, 30_000)
    }.onFailure { learnedIrStatuses[deviceId] = it.message.orEmpty() }.isSuccess

    internal fun learnLastIr(deviceId: String, receivedAt: Long, role: String): Boolean = runCatching {
        require(role == "admin") { "Somente admin pode gravar sinais de teste" }
        require(store.liveMode) { "Selecione o modo real para gravar sinais" }
        val signal = requireNotNull(testIrSignals[deviceId]) { "Aguardando um sinal do controle original" }
        require(signal.receivedAt == receivedAt) { "Um novo sinal chegou. Confira o código e grave novamente." }
        store.learnIr(signal)
        learningIr[deviceId] = false
        val protocols = supportedAcProtocols[deviceId].orEmpty()
        val decoded = signal.acRemote?.takeIf { it.protocol in protocols }
        if (decoded != null || signal.protocol in protocols) {
            val profile = decoded ?: AcRemoteProfile(signal.protocol, model = 1)
            store.saveAcRemote(deviceId, profile)
            acPowers[deviceId] = profile.power
            acTemperatures[deviceId] = profile.temperature
            acStatuses[deviceId] = "Protocolo ${profile.protocol} configurado para os controles e automações."
            learnedIrStatuses[deviceId] = "Protocolo ${profile.protocol} aprendido e aplicado a todo o sistema."
        } else {
            learnedIrStatuses[deviceId] = "Sinal ${signal.protocol} gravado. O firmware não anunciou controle de ar para este protocolo; use a busca para configurar os demais comandos."
        }
        save()
    }.onFailure {
        learnedIrStatuses[deviceId] = it.message ?: "Não foi possível gravar o sinal."
    }.isSuccess

    internal fun canSendLearnedIr(deviceId: String): Boolean = canSendTestIr(deviceId) &&
        store.learnedIrSignals[deviceId]?.replayProblem == null &&
        deviceId in store.learnedIrSignals && learnedIrPending[deviceId] != true

    internal fun sendLearnedIr(deviceId: String, role: String): Boolean = runCatching {
        require(role == "admin") { "Somente admin pode enviar sinais de teste" }
        require(canSendLearnedIr(deviceId)) { "Grave um sinal válido e conecte o ESP no modo real antes de enviar." }
        val broker = requireNotNull(mqtt) { "MQTT indisponível" }
        val command = store.learnedIrSignals.getValue(deviceId).command().toString().toByteArray(Charsets.UTF_8)
        learnedIrPending[deviceId] = true
        learnedIrStatuses[deviceId] = "Enviando sinal gravado para $deviceId…"
        mqttCommandExecutor.execute {
            val result = runCatching {
                val clients = broker.publish("winterhold/$deviceId/ir/enviar", command)
                require(clients > 0) { "Nenhum ESP inscrito para receber este sinal" }
            }
            main.post {
                learnedIrPending[deviceId] = false
                learnedIrStatuses[deviceId] = result.fold(
                    { "Sinal gravado enviado ao ESP. Confira a resposta do aparelho." },
                    { "Falha ao enviar sinal: ${it.message ?: "erro MQTT"}" })
            }
        }
    }.onFailure {
        learnedIrStatuses[deviceId] = it.message ?: "Não foi possível enviar o sinal."
    }.isSuccess

    internal fun acCandidateFor(deviceId: String): AcRemoteProfile? = acCandidates[deviceId]
        ?: supportedAcProtocols[deviceId]?.firstOrNull()?.let { AcRemoteProfile(it, model = 1) }

    internal fun stepAcProtocol(deviceId: String, direction: Int, role: String): Boolean = runCatching {
        require(role == "admin" && store.liveMode) { "Configuração disponível somente para admin no modo real" }
        require(direction == -1 || direction == 1) { "Direção inválida" }
        require(deviceId !in pendingAcRequests) { "Aguarde a emissão do teste anterior" }
        val protocols = supportedAcProtocols[deviceId].orEmpty()
        require(protocols.isNotEmpty()) { "Aguardando lista de protocolos do firmware" }
        val index = protocols.indexOf(acCandidateFor(deviceId)?.protocol).coerceAtLeast(0)
        val next = (index + direction + protocols.size) % protocols.size
        acCandidates[deviceId] = AcRemoteProfile(protocols[next], model = 1)
        learnedIrStatuses[deviceId] = "Protocolo ${next + 1}/${protocols.size}: ${protocols[next]}. Teste e observe o ar."
    }.onFailure { learnedIrStatuses[deviceId] = it.message.orEmpty() }.isSuccess

    internal fun testAcProtocol(deviceId: String, model: Int, role: String): Boolean = runCatching {
        require(role == "admin") { "Somente admin pode testar protocolos" }
        val profile = requireNotNull(acCandidateFor(deviceId)) { "Aguardando protocolos do firmware" }
            .copy(model = model, power = true, temperature = 25, mode = 1).validated()
        acCandidates[deviceId] = profile
        testedAcCandidates.remove(deviceId)
        dispatchAcProfile(deviceId, profile, setup = true)
    }.onFailure { learnedIrStatuses[deviceId] = it.message.orEmpty() }.isSuccess

    internal fun confirmAcProtocol(deviceId: String, protocol: String, model: Int, role: String): Boolean = runCatching {
        require(role == "admin" && store.liveMode) { "Somente admin pode configurar protocolos reais" }
        val profile = requireNotNull(acCandidateFor(deviceId)) { "Selecione um protocolo" }
        require(profile.protocol == protocol && profile.model == model && testedAcCandidates[deviceId] == profile) {
            "Teste este protocolo/modelo e aguarde a emissão antes de confirmar que o ar respondeu."
        }
        require(deviceId !in pendingAcRequests) { "Aguarde a emissão do teste" }
        store.saveAcRemote(deviceId, profile)
        acPowers[deviceId] = profile.power
        acTemperatures[deviceId] = profile.temperature
        learnedIrStatuses[deviceId] = "Protocolo $protocol salvo para todos os controles e automações deste ambiente."
        acStatuses[deviceId] = learnedIrStatuses.getValue(deviceId)
        save()
    }.onFailure { learnedIrStatuses[deviceId] = it.message.orEmpty() }.isSuccess

    internal fun acRemotePending(deviceId: String): Boolean = deviceId in pendingAcRequests

    private fun dispatchAcProfile(deviceId: String, profile: AcRemoteProfile, setup: Boolean = false) {
        require(canSendTestIr(deviceId)) { "Emissão IR indisponível no modo atual" }
        require(profile.protocol in supportedAcProtocols[deviceId].orEmpty()) { "O ESP não anunciou suporte ao protocolo ${profile.protocol}; conecte o firmware atualizado." }
        require(deviceId !in pendingAcRequests) { "Aguarde a confirmação de emissão anterior" }
        val broker = requireNotNull(mqtt)
        val request = AcRequest(UUID.randomUUID().toString(), profile.validated(), setup)
        pendingAcRequests[deviceId] = request
        acStatuses[deviceId] = "Enviando ${profile.protocol}; aguardando emissão do ESP…"
        if (setup) learnedIrStatuses[deviceId] = acStatuses.getValue(deviceId)
        val command = profile.command(request.id).toString().toByteArray(Charsets.UTF_8)
        mqttCommandExecutor.execute {
            val result = runCatching {
                require(broker.publish("winterhold/$deviceId/ir/enviar", command) > 0) { "Nenhum ESP inscrito para receber comandos" }
            }
            main.post {
                if (result.isFailure) recordIrResult(deviceId, request.id, false, result.exceptionOrNull()?.message.orEmpty())
            }
        }
        main.postDelayed({
            if (pendingAcRequests[deviceId]?.id == request.id)
                recordIrResult(deviceId, request.id, false, "O ESP não confirmou a emissão IR. Confira a conexão e o firmware.")
        }, 10_000)
    }

    internal fun recordIrResult(deviceId: String, requestId: String, ok: Boolean, error: String) {
        val request = pendingAcRequests[deviceId]?.takeIf { it.id == requestId } ?: return
        pendingAcRequests.remove(deviceId)
        val message = if (ok) "IR ${request.profile.protocol} emitido pelo ESP. Confira a resposta do ar."
            else "Falha na emissão IR: $error"
        acStatuses[deviceId] = message
        if (request.setup) {
            if (ok) testedAcCandidates[deviceId] = request.profile
            learnedIrStatuses[deviceId] = message
        }
    }

    fun sendTestAc(deviceId: String, power: Boolean?, temperature: Int? = null) {
        require(deviceId.matches(Regex("[A-Za-z0-9_-]{1,40}")))
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { sendTestAc(deviceId, power, temperature) }
            return
        }
        val broker = mqtt
        if (broker == null || !mqttStatus.startsWith("Recebendo")) {
            acStatuses[deviceId] = "MQTT indisponível; inicie a central para enviar IR."
            return
        }
        if (!store.liveMode) {
            acStatuses[deviceId] = "Comando IR bloqueado no modo demonstração."
            return
        }

        store.acRemotes[deviceId]?.let { configured ->
            val desired = configured.copy(power = power ?: configured.power,
                temperature = temperature ?: configured.temperature)
            runCatching {
                dispatchAcProfile(deviceId, desired)
                store.saveAcRemote(deviceId, desired)
                acPowers[deviceId] = desired.power
                acTemperatures[deviceId] = desired.temperature
                save()
            }.onFailure { acStatuses[deviceId] = it.message.orEmpty() }
            return
        }

        val raw = when {
            power == false -> 0xB27BE0
            temperature != null -> {
                require(temperature in 17..30) { "Temperatura COOLIX deve estar entre 17 e 30 °C" }
                val tempCodes = intArrayOf(0, 1, 3, 2, 6, 7, 5, 4, 12, 13, 9, 8, 10, 11)
                val code = tempCodes[temperature - 17]
                acTemperatures[deviceId] = temperature
                acPowers[deviceId] = true
                0xB21F00 or (code shl 4) or 0x08
            }
            power == true -> {
                val code = intArrayOf(0, 1, 3, 2, 6, 7, 5, 4, 12, 13, 9, 8, 10, 11)[acTemperatureFor(deviceId) - 17]
                acPowers[deviceId] = true
                0xB21F00 or (code shl 4) or 0x08
            }
            else -> return
        }

        if (power == false) acPowers[deviceId] = false
        val command = JSONObject()
            .put("protocol", "COOLIX")
            .put("bits", 24)
            .put("value", "0x%06X".format(raw))
            .put("repeat", 0)
        mqttCommandExecutor.execute {
            val result = runCatching {
                val topic = "winterhold/$deviceId/ir/enviar"
                val clients = broker.publish(topic, command.toString().toByteArray(Charsets.UTF_8))
                require(clients > 0) { "Nenhum ESP inscrito em $topic" }
            }
            main.post {
                result.fold(
                    {
                        acStatuses[deviceId] = if (power == false) "Comando COOLIX enviado: desligar"
                        else "Comando COOLIX enviado: ligar ${acTemperatureFor(deviceId)} °C"
                    },
                    { acStatuses[deviceId] = "Falha ao enviar IR: ${it.message ?: "erro MQTT"}" }
                )
            }
        }
    }

    fun toggleTestRelay(deviceId: String) {
        require(deviceId.matches(Regex("[A-Za-z0-9_-]{1,40}"))) { "Identificador do dispositivo inválido" }
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { toggleTestRelay(deviceId) }
            return
        }
        val broker = mqtt
        if (broker == null) {
            testCommandStatus = "MQTT indisponível; inicie a central para enviar comandos."
            return
        }
        val currentRelay = testRelayStates[deviceId]
        val telemetryAt = store.lastSeen[deviceId]
        val now = System.currentTimeMillis()
        if (!mqttStatus.startsWith("Recebendo") || currentRelay == null || telemetryAt == null ||
            (relayStateRequiredAfter[deviceId]?.let { currentRelay.second >= it } == false) ||
            now - currentRelay.second !in 0..15_000L ||
            now - telemetryAt !in 0..15_000L) {
            testCommandStatus = "Estado do relé ou telemetria desatualizados; aguardando confirmação recente do dispositivo."
            return
        }
        if (testCommandPending) {
            testCommandStatus = "Aguarde a confirmação do comando anterior."
            return
        }
        val high = currentRelay.first == "LOW"
        val value = if (high) "HIGH" else "LOW"
        val sequence = ++relayCommandSequence
        expectedRelayState = deviceId to value
        val commandStartedAt = System.currentTimeMillis()
        relayStateRequiredAfter[deviceId] = commandStartedAt
        testCommandPending = true
        testCommandStatus = "Enviando comando para $deviceId…"
        mqttCommandExecutor.execute {
            val result = runCatching {
                val topic = "winterhold/$deviceId/rele/set"
                val clients = broker.publish(topic, value.toByteArray(Charsets.UTF_8))
                require(clients > 0) { "Nenhum dispositivo inscrito em $topic" }
                Unit
            }
            main.post {
                if (relayCommandSequence != sequence) return@post
                result.fold(
                    {
                        if (expectedRelayState == (deviceId to value)) {
                            testCommandStatus = "Comando $value enviado para $deviceId; aguardando confirmação do relé."
                            main.postDelayed({
                                if (relayCommandSequence == sequence && testCommandPending) {
                                    expectedRelayState = null
                                    relayStateRequiredAfter[deviceId] = System.currentTimeMillis()
                                    testCommandPending = false
                                    testCommandStatus = "Comando enviado, mas o ESP não confirmou o estado do relé."
                                }
                            }, 5_000)
                        }
                    },
                    {
                        relayStateRequiredAfter[deviceId] = System.currentTimeMillis()
                        expectedRelayState = null
                        testCommandPending = false
                        testCommandStatus = "Falha ao enviar comando: ${it.message ?: "erro MQTT"}"
                    }
                )
            }
        }
    }

    private fun recordRelayState(deviceId: String, state: String, receivedAt: Long) {
        testRelayStates[deviceId] = state to receivedAt
        val requiredAfter = relayStateRequiredAfter[deviceId]
        if (requiredAfter != null && receivedAt >= requiredAfter) {
            if (expectedRelayState == (deviceId to state)) {
                relayStateRequiredAfter.remove(deviceId)
                expectedRelayState = null
                testCommandPending = false
                testCommandStatus = "Relé confirmado em $state."
            } else if (expectedRelayState == null) {
                relayStateRequiredAfter.remove(deviceId)
            }
        }
    }

    fun ensureStarted(context: Context) {
        prepare(context)
        EmbeddedBridge.ensureStarted()
        if (server != null) {
            if (mqtt == null) startMqtt(context) else mqttDiscovery?.refresh()
            return
        }
        try {
            server = DemoHttpServer(context.applicationContext, store).also { it.start() }
            startMqtt(context)
            active = true
            status = "Central ativa · web na porta $PORT"
            refreshUrls()
            save()
            main.postDelayed(advance, 5_000)
        } catch (error: Exception) {
            status = "Não foi possível iniciar a web: ${error.message}"
        }
    }

    private var mqttDiscovery: MqttDiscovery? = null

    fun mqttSubscriptions(): Map<String, List<String>> = mqtt?.subscriptions().orEmpty()

    private fun startMqtt(context: Context) {
        try {
            mqtt = MqttIngress(mqttSecret, { reading ->
                main.post { runCatching { store.ingest(reading); delivery?.dispatch(store, store.events); save() } }
            }, onPresence = { deviceId, detected, receivedAt ->
                main.post {
                    testPresence[deviceId] = detected to receivedAt
                    acPresenceGuard.observePresence(deviceId, detected, receivedAt)
                }
            }, onIrSignal = { signal ->
                main.post { recordTestIrSignal(signal) }
            }, onRelayState = { deviceId, state, receivedAt ->
                main.post { recordRelayState(deviceId, state, receivedAt) }
            }, onAcProtocols = { deviceId, protocols, reset ->
                main.post {
                    val current = if (reset) emptyList() else supportedAcProtocols[deviceId].orEmpty()
                    supportedAcProtocols[deviceId] = (current + protocols).distinct().take(256)
                }
            }, onIrResult = { deviceId, requestId, ok, error ->
                main.post { recordIrResult(deviceId, requestId, ok, error) }
            }).also { it.start() }
            mqttDiscovery?.stop()
            mqttDiscovery = MqttDiscovery(context.applicationContext, mqttSecret).also { it.start() }
            mqttStatus = "Recebendo MQTT local (telemetria e comandos) na porta 1883"
        } catch (error: Exception) {
            mqttStatus = "MQTT indisponível: ${error.message}"
        }
    }

    fun stop() {
        EmbeddedBridge.stop()
        main.removeCallbacks(advance)
        save()
        server?.stop()
        server = null
        mqttDiscovery?.stop()
        mqttDiscovery = null
        mqtt?.stop()
        mqtt = null
        supportedAcProtocols.clear()
        pendingAcRequests.clear()
        testedAcCandidates.clear()
        learningIr.clear()
        mqttStatus = "MQTT parado"
        active = false
        urls = emptyList()
        status = "Central parada; retome para acessar pela web"
    }

    fun reportStartFailure(error: Exception) {
        status = "Não foi possível iniciar a central: ${error.message}"
    }

    fun refreshUrls() {
        if (server == null) { urls = emptyList(); return }
        val addresses = try {
            Collections.list(NetworkInterface.getNetworkInterfaces()).flatMap { network ->
                Collections.list(network.inetAddresses).filterIsInstance<Inet4Address>()
                    .filter { !it.isLoopbackAddress && !it.isLinkLocalAddress }
                    .map { it.hostAddress.orEmpty() }
            }.distinct().sortedBy { !InetAddress.getByName(it).isSiteLocalAddress }
        } catch (_: Exception) { emptyList() }
        urls = addresses.map { "https://$it:8792/" }
        if (urls.isEmpty()) urls = listOf("http://127.0.0.1:$PORT/")
    }
}

internal class DemoHttpServer(
    private val context: Context,
    private val store: DemoStore
) {
    private val main = Handler(Looper.getMainLooper())
    private val workers = java.util.concurrent.ThreadPoolExecutor(4, 8, 30, TimeUnit.SECONDS, java.util.concurrent.ArrayBlockingQueue(32))
    private lateinit var listener: ServerSocket
    private var tlsListener: ServerSocket? = null
    private val assets = mapOf(
        "/" to ("index.html" to "text/html; charset=utf-8"),
        "/index.html" to ("index.html" to "text/html; charset=utf-8"),
        "/app.js" to ("app.js" to "text/javascript; charset=utf-8"),
        "/demo.js" to ("demo.js" to "text/javascript; charset=utf-8"),
        "/styles.css" to ("styles.css" to "text/css; charset=utf-8"),
        "/favicon.svg" to ("favicon.svg" to "image/svg+xml")
    )

    fun start() {
        listener = ServerSocket().apply {
            reuseAddress = true
            bind(java.net.InetSocketAddress(InetAddress.getByName("0.0.0.0"), DemoCentral.PORT), 50)
        }
        try {
            tlsListener = WebTls.context().serverSocketFactory.createServerSocket(8792)
            accept(tlsListener!!)
            accept(listener)
        } catch (error: Exception) { listener.close(); tlsListener?.close(); throw error }
    }
    private fun accept(server: ServerSocket) {
        Thread({
            while (!server.isClosed) {
                try {
                    val socket = server.accept()
                    workers.execute { socket.use { serve(it) } }
                } catch (_: Exception) { if (server.isClosed) return@Thread }
            }
        }, "winterhold-web").apply { isDaemon = true; start() }
    }
    fun stop() {
        listener.close(); tlsListener?.close(); workers.shutdownNow()
    }

    private fun serve(socket: Socket) {
        try {
            socket.soTimeout = 5_000
            val input = BufferedInputStream(socket.getInputStream())
            val first = readLine(input) ?: return
            val parts = first.split(' ')
            if (parts.size != 3) return respond(socket, 400, "text/plain", ByteArray(0))
            val method = parts[0]
            val route = parts[1].substringBefore('?')
            val headers = mutableMapOf<String, String>()
            for (i in 0 until 32) {
                val line = readLine(input) ?: return
                if (line.isEmpty()) break
                val delimiter = line.indexOf(':')
                if (delimiter > 0) headers[line.substring(0, delimiter).lowercase(Locale.ROOT)] =
                    line.substring(delimiter + 1).trim()
            }
            if (route == "/healthz" && method == "GET") {
                return respond(socket, 200, "application/json", """{"status":"ok","mode":"android-central","service":"winterhold-apk"}""".toByteArray())
            }
            val secure = socket is javax.net.ssl.SSLSocket
            val local = socket.inetAddress.isLoopbackAddress
            val token = headers["cookie"].orEmpty().split(';').map { it.trim() }
                .firstOrNull { it.startsWith("winterhold_session=") }?.substringAfter('=').orEmpty()
            if (route.startsWith("/api/")) {
                if (!secure && !local) return respond(socket, 403, "application/json", "{\"error\":\"Use HTTPS na porta 8792\"}".toByteArray())
                if (method == "POST" && headers["x-winterhold-request"] != "1")
                    return respond(socket, 403, "application/json", ByteArray(0))
                val origin = headers["origin"]
                if (origin != null && origin != "${if (secure) "https" else "http"}://${headers["host"]}")
                    return respond(socket, 403, "application/json", ByteArray(0))
                if (route == "/api/v1/login" && method == "POST") {
                    val action = readBody(input, headers)
                    val (code, session) = DemoCentral.webUsers!!.login(action.optString("username"), action.optString("password"), socket.inetAddress.hostAddress.orEmpty())
                    return respond(socket, code, "application/json", (if (code == 200) "{\"status\":\"authenticated\"}" else
                        "{\"error\":\"${if (code == 429) "Muitas tentativas; aguarde 60 segundos" else "Usuário ou senha inválidos"}\"}").toByteArray(),
                        extra = if (session != null) "Set-Cookie: winterhold_session=$session; Path=/; HttpOnly; SameSite=Strict; Max-Age=28800${if (secure) "; Secure" else ""}\r\n" else "")
                }
                if (DemoCentral.webUsers?.acceptsSession(token) != true)
                    return respond(socket, 401, "application/json", "{\"error\":\"Entre com usuário e senha\"}".toByteArray())
                if (route == "/api/v1/bridge" && DemoCentral.webUsers?.roleForSession(token) != "admin")
                    return respond(socket, 403, "application/json", "{\"error\":\"Ação exclusiva do admin\"}".toByteArray())
                if (route == "/api/v1/logout" && method == "POST") {
                    DemoCentral.webUsers?.logout(token)
                    return respond(socket, 200, "application/json", "{}".toByteArray(), extra =
                        "Set-Cookie: winterhold_session=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0${if (secure) "; Secure" else ""}\r\n")
                }
            }
            if (route == "/api/v1/state" || route == "/api/v1/action" || route == "/api/v1/bridge") {
                try {
                    if (route == "/api/v1/bridge" && method in setOf("GET", "POST")) {
                        val settings = DeliverySettings(context)
                        require(settings.bridgeUrl.isNotBlank() && settings.bridgeToken.isNotBlank()) { "Configure a ponte" }
                        val connection = java.net.URL("${settings.bridgeUrl}/${if (method == "POST") "relink" else "status"}").openConnection() as java.net.HttpURLConnection
                        try {
                            connection.requestMethod = method
                            connection.connectTimeout = 3000; connection.readTimeout = 5000
                            connection.instanceFollowRedirects = false
                            connection.setRequestProperty("Authorization", "Bearer ${settings.bridgeToken}")
                            require(connection.responseCode in setOf(200, 202)) { "Ponte indisponível: HTTP ${connection.responseCode}" }
                            val body = java.io.ByteArrayOutputStream()
                            connection.inputStream.use { stream ->
                                val chunk = ByteArray(4096)
                                while (true) {
                                    val count = stream.read(chunk)
                                    if (count < 0) break
                                    require(body.size() + count <= 100_000) { "Resposta da ponte muito longa" }
                                    body.write(chunk, 0, count)
                                }
                            }
                            return respond(socket, 200, "application/json", body.toByteArray())
                        } finally { connection.disconnect() }
                    }
                    val json = when {
                        route == "/api/v1/state" && method == "GET" ->
                            onMain { snapshot(DemoCentral.webUsers?.roleForSession(token).orEmpty()) }
                        route == "/api/v1/action" && method == "POST" -> {
                            val action = readBody(input, headers)
                            val actor = DemoCentral.webUsers?.userForSession(token)
                                ?: throw IllegalArgumentException("Sessão inválida")
                            val role = actor.role
                            onMain { applyAction(action, role, actor); DemoCentral.dispatchPending(); DemoCentral.save(); snapshot(role) }
                        }
                        else -> return respond(socket, 405, "application/json", ByteArray(0))
                    }
                    return respond(socket, 200, "application/json", json.toString().toByteArray(StandardCharsets.UTF_8))
                } catch (error: IllegalArgumentException) {
                    return respond(socket, 400, "application/json",
                        JSONObject().put("error", error.message ?: "Ação inválida").toString().toByteArray())
                }
            }
            if (method != "GET" && method != "HEAD") return respond(socket, 405, "text/plain", ByteArray(0))
            val asset = assets[route] ?: return respond(socket, 404, "text/plain", ByteArray(0))
            val body = context.assets.open(asset.first).use { it.readBytes() }
            respond(socket, 200, asset.second, body, method == "HEAD")
        } catch (error: Exception) {
            android.util.Log.w("WinterholdHttp", "HTTP/TLS request failed: ${error.javaClass.simpleName}: ${error.message?.take(160)}")
            try { respond(socket, 500, "text/plain", ByteArray(0)) } catch (_: Exception) { }
        }
    }

    private fun readBody(input: BufferedInputStream, headers: Map<String, String>): JSONObject {
        val length = headers["content-length"]?.toIntOrNull() ?: -1
        require(length in 1..8192 && headers["transfer-encoding"] == null) { "Corpo inválido" }
        val bytes = ByteArray(length)
        java.io.DataInputStream(input).readFully(bytes)
        return JSONObject(String(bytes, StandardCharsets.UTF_8))
    }
    private fun readLine(input: BufferedInputStream): String? {
        val out = java.io.ByteArrayOutputStream()
        while (out.size() < 8192) {
            val byte = input.read()
            if (byte < 0) return null
            if (byte == 10) return out.toString("UTF-8").trimEnd('\r')
            out.write(byte)
        }
        throw IllegalArgumentException("Cabeçalho muito longo")
    }

    private fun respond(socket: Socket, code: Int, type: String, body: ByteArray, head: Boolean = false, extra: String = "") {
        val reason = when (code) { 200 -> "OK"; 400 -> "Bad Request"; 401 -> "Unauthorized"; 403 -> "Forbidden"; 429 -> "Too Many Requests";
            404 -> "Not Found"; 405 -> "Method Not Allowed"; else -> "Internal Server Error" }
        val header = "HTTP/1.1 $code $reason\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\n" +
            "${extra}Connection: close\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\n" +
            "Referrer-Policy: no-referrer\r\nContent-Security-Policy: default-src 'self'; script-src 'self'; style-src 'self'; connect-src 'self'; img-src 'self' data:; object-src 'none'; base-uri 'none'\r\n\r\n"
        socket.getOutputStream().apply {
            write(header.toByteArray(StandardCharsets.UTF_8))
            if (!head) write(body)
            flush()
        }
    }

    private fun onMain(block: () -> JSONObject): JSONObject {
        val done = CountDownLatch(1)
        val result = AtomicReference<JSONObject>()
        val failure = AtomicReference<Throwable>()
        main.post {
            try { result.set(block()) } catch (error: Throwable) { failure.set(error) }
            finally { done.countDown() }
        }
        require(done.await(3, TimeUnit.SECONDS)) { "Central indisponível" }
        failure.get()?.let { throw it }
        return result.get()
    }

    private fun snapshot(role: String): JSONObject {
        val battery = (context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager)
            .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 }
        val memory = ActivityManager.MemoryInfo().also {
            (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(it)
        }
        val storage = StatFs(Environment.getDataDirectory().path)
        val uptimeMinutes = SystemClock.elapsedRealtime() / 60_000
        val health = JSONObject()
            .put("battery", battery ?: JSONObject.NULL)
            .put("memory", if (memory.totalMem > 0) ((memory.totalMem - memory.availMem) * 100 / memory.totalMem).toInt() else JSONObject.NULL)
            .put("storage", if (storage.totalBytes > 0) ((storage.totalBytes - storage.availableBytes) * 100 / storage.totalBytes).toInt() else JSONObject.NULL)
            .put("uptime", "${uptimeMinutes / 60}h ${uptimeMinutes % 60}min")
        return JSONObject()
            .put("role", role)
            .put("samples", JSONArray(if (role == "admin") store.visibleReadings.map { JSONObject()
                .put("time", it.time).put("temperature", it.temperature ?: JSONObject.NULL)
                .put("humidity", it.humidity ?: JSONObject.NULL)
                .put("deviceId", it.deviceId ?: JSONObject.NULL) } else emptyList<JSONObject>()))
            .put("events", JSONArray(if (role == "admin") store.events.map { JSONObject()
                .put("id", it.id).put("time", it.time)
                .put("metric", it.metric?.name?.lowercase(Locale.ROOT) ?: JSONObject.NULL)
                .put("title", it.title).put("detail", it.detail)
                .put("severity", it.severity.name.lowercase(Locale.ROOT))
                .put("resolved", it.resolved).put("simulated", it.simulated)
                .put("deviceId", it.deviceId ?: JSONObject.NULL) } else emptyList<JSONObject>()))
            .put("contacts", JSONArray(if (role == "admin") store.contacts.map { JSONObject()
                .put("id", it.id).put("name", it.name).put("role", it.role)
                .put("phone", it.phone).put("email", it.email)
                .put("metrics", JSONArray(it.metrics.map { m -> m.name.lowercase(Locale.ROOT) }))
                .put("channels", JSONArray(it.channels.map { c -> c.name.lowercase(Locale.ROOT) }))
                .put("active", it.active) } else emptyList<JSONObject>()))
            .put("limits", JSONObject().put("temperature", store.temperatureLimit.toInt())
                .put("humidity", store.humidityLimit.toInt()))
            .put("enabledChannels", JSONArray(store.enabledChannels.map { it.name.lowercase(Locale.ROOT) }))
            .put("running", store.simulationRunning).put("offline", store.offlineDemo)
            .put("mode", if (store.liveMode) "esp" else "demo")
            .put("selectedDeviceId", store.currentDeviceId ?: JSONObject.NULL)
            .put("deliveries", JSONArray(if (role == "admin") store.events.flatMap { event -> store.contacts.flatMap { contact ->
                Channel.entries.mapNotNull { channel -> deliveryStatus(event, contact, channel) }
            } }.take(100) else emptyList<JSONObject>()))
            .put("devices", JSONArray(store.currentEnvironments.values.sortedBy { it.name }.map { profile -> JSONObject()
                .put("id", profile.deviceId).put("name", profile.name).put("icon", profile.icon).put("favorite", profile.favorite)
                .put("isTestPoint", profile.isTestPoint || profile.deviceId == EnvironmentProfile.TEST_POINT_ID)
                .put("doorType", if (role == "student") JSONObject.NULL else profile.doorType)
                .put("guardStaffId", if (role == "student") "" else profile.guardStaffId)
                    .put("guardName", if (role == "student") "" else
                        DemoCentral.webUsers?.users?.firstOrNull { it.id == profile.guardStaffId }?.name.orEmpty())
                    .put("guardPhone", if (role == "admin")
                        DemoCentral.webUsers?.users?.firstOrNull { it.id == profile.guardStaffId }?.phone.orEmpty() else "")
                    .put("doorState", if (role == "student") JSONObject.NULL else profile.doorState)
                    .put("doorStateAt", if (role == "student") JSONObject.NULL else profile.doorStateAt)
                .put("lastSeen", store.lastSeen[profile.deviceId] ?: JSONObject.NULL)
                .put("online", if (store.liveMode) store.lastSeen[profile.deviceId]?.let { store.now - it in 0..15_000L } ?: false else !store.offlineDemo)
                .put("limits", JSONObject().apply {
                    if (role != "student") {
                        put("temperatureMin", profile.temperatureMin).put("temperatureMax", profile.temperatureMax)
                        put("humidityMin", profile.humidityMin).put("humidityMax", profile.humidityMax)
                    }
                }) }))
            .put("staffUsers", JSONArray(if (role == "admin") DemoCentral.webUsers?.users?.filter {
                it.role == "staff" && it.active && it.phone.isNotBlank()
            }?.map {
                JSONObject().put("id", it.id).put("name", it.name).put("phone", it.phone)
            } ?: emptyList<JSONObject>() else emptyList<JSONObject>()))
            .put("acSchedules", JSONArray(if (DemoCentral.can(role, "schedule")) store.acSchedules.map { schedule -> JSONObject()
                .put("id", schedule.id).put("deviceId", schedule.deviceId).put("days", JSONArray(schedule.days.sorted()))
                .put("start", schedule.start).put("end", schedule.end).put("enabled", schedule.enabled) }
                else emptyList<JSONObject>()))
            .put("doorAccessLogs", JSONArray(if (role == "admin" || role == "staff") store.doorAccessLogs.map { entry ->
                JSONObject().put("id", entry.id).put("deviceId", entry.deviceId)
                    .put("roomName", entry.roomName).put("time", entry.time)
                    .put("actorId", entry.actorId).put("actorName", entry.actorName)
                    .put("actorRole", entry.actorRole).put("action", entry.action)
                    .put("method", entry.method).put("status", entry.status).put("detail", entry.detail)
            } else emptyList<JSONObject>()))
            .put("scheduleMigrationNotice", if (DemoCentral.can(role, "schedule")) store.scheduleMigrationNotice else "")
            .put("physicalTests", JSONArray(if (store.liveMode && role == "admin")
                (store.environments.keys + DemoCentral.testPresence.keys + DemoCentral.testIrSignals.keys +
                    DemoCentral.testRelayStates.keys + store.learnedIrSignals.keys + store.acRemotes.keys +
                    DemoCentral.supportedAcProtocols.keys).distinct().sorted().map { physicalTestSnapshot(it) }
                else emptyList<JSONObject>()))
            .put("relayControl", store.selectedDeviceId?.takeIf { store.liveMode }?.let {
                if (role == "admin") physicalTestSnapshot(it) else acControlSnapshot(it)
            }
                ?: JSONObject.NULL)
            .put("mqttAvailable", DemoCentral.mqttStatus.startsWith("Recebendo"))
            .put("mqttSubscriptions", if (role == "admin") JSONObject(DemoCentral.mqttSubscriptions()) else JSONObject())
            .put("doorStatus", if (DemoCentral.can(role, "door")) DemoCentral.doorStatus else "")
            .put("scheduleStatus", if (DemoCentral.can(role, "schedule")) DemoCentral.scheduleStatus else "")
            .put("settings", DeliverySettings(context).let { settings -> JSONObject()
                .put("smtpHost", if (role == "admin") settings.smtpHost else "")
                .put("smtpUser", if (role == "admin") settings.smtpUser else "")
                .put("smtpFrom", if (role == "admin") settings.smtpFrom else "")
                .put("smtpConfigured", role == "admin" && settings.smtpPassword.isNotEmpty())
                .put("bridgeRuntime", if (role == "admin") EmbeddedBridge.status else "")
                .put("tlsFingerprint", if (role == "admin") WebTls.fingerprint else "")
                .put("bridgeUrl", if (role == "admin") settings.bridgeUrl else "")
                .put("bridgeConfigured", role == "admin" && settings.bridgeToken.isNotEmpty())
                .put("mqttSecret", if (role == "admin") DemoCentral.mqttSecret else JSONObject.NULL)
                .put("mqttStatus", DemoCentral.mqttStatus)
                .put("webStatus", DemoCentral.status).put("webUrls", JSONArray(DemoCentral.urls))
                .put("smsGranted", context.checkSelfPermission(android.Manifest.permission.SEND_SMS) == android.content.pm.PackageManager.PERMISSION_GRANTED)
                .put("notificationsGranted", android.os.Build.VERSION.SDK_INT < 33 ||
                    context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED)
                .put("batteryExempt", CentralService.batteryExempt(context)) })
            .put("deviceHealth", health)
    }

    // Include devices seen only through PIR/IR before their first valid sensor sample.
    private fun acControlSnapshot(id: String): JSONObject = JSONObject()
        .put("deviceId", id)
        .put("irAvailable", DemoCentral.canControlAc(id))
        .put("acPower", DemoCentral.acPowerFor(id))
        .put("acTemperature", DemoCentral.acTemperatureFor(id))
        .put("acStatus", DemoCentral.acStatusFor(id))
        .put("acProtocol", DemoCentral.acProtocolFor(id))
        .put("acConfigured", id in store.acRemotes)
        .put("acRemotePending", DemoCentral.acRemotePending(id))

    private fun physicalTestSnapshot(id: String): JSONObject {
        val latest = store.liveReadings.firstOrNull { it.deviceId == id }
        val room = store.environments[id]
        return JSONObject()
            .put("deviceId", id).put("name", store.environments[id]?.name ?: id)
            .put("isTestPoint", store.environments[id]?.isTestPoint
                ?: id == EnvironmentProfile.TEST_POINT_ID)
            .put("doorType", room?.doorType ?: "electric")
            .put("guardStaffId", room?.guardStaffId.orEmpty())
            .put("guardName", DemoCentral.webUsers?.users?.firstOrNull { it.id == room?.guardStaffId }?.name.orEmpty())
            .put("doorState", room?.doorState ?: "closed")
            .put("doorStateAt", room?.doorStateAt ?: 0L)
            .put("temperature", latest?.temperature ?: JSONObject.NULL)
            .put("humidity", latest?.humidity ?: JSONObject.NULL)
            .put("lastSeen", store.lastSeen[id] ?: JSONObject.NULL)
            .put("presenceAt", DemoCentral.testPresence[id]?.second ?: JSONObject.NULL)
            .put("relayAt", DemoCentral.testRelayStates[id]?.second ?: JSONObject.NULL)
            .put("state", DemoCentral.testRelayStates[id]?.first ?: JSONObject.NULL)
            .put("available", DemoCentral.canToggleTestRelay(id))
            .put("irAvailable", DemoCentral.canControlAc(id))
            .put("acPower", DemoCentral.acPowerFor(id))
            .put("acTemperature", DemoCentral.acTemperatureFor(id))
            .put("acStatus", DemoCentral.acStatusFor(id))
            .put("acProtocol", DemoCentral.acProtocolFor(id))
            .put("acConfigured", id in store.acRemotes)
            .put("acProtocols", JSONArray(DemoCentral.supportedAcProtocols[id].orEmpty()))
            .put("acCandidate", DemoCentral.acCandidateFor(id)?.json() ?: JSONObject.NULL)
            .put("acCandidateTested", DemoCentral.acCandidateFor(id)?.let {
                DemoCentral.testedAcCandidates[id] == it
            } ?: false)
            .put("acRemotePending", DemoCentral.acRemotePending(id))
            .put("learningIr", DemoCentral.learningIr[id] == true)
            .put("pending", DemoCentral.testCommandPending).put("status", DemoCentral.testCommandStatus)
            .put("presence", DemoCentral.testPresence[id]?.first ?: JSONObject.NULL)
            .put("ir", DemoCentral.testIrSignals[id]?.json() ?: JSONObject.NULL)
            .put("learnedIr", store.learnedIrSignals[id]?.json() ?: JSONObject.NULL)
            .put("learnedIrAvailable", DemoCentral.canSendLearnedIr(id))
            .put("learnedIrPending", DemoCentral.learnedIrPending[id] == true)
            .put("learnedIrStatus", DemoCentral.learnedIrStatuses[id].orEmpty())
    }

    private fun applyAction(action: JSONObject, role: String, actor: WebUser? = null) {
        when (action.optString("type")) {
            "beginIrLearning", "stepAcProtocol", "testAcProtocol", "confirmAcProtocol" -> {
                val id = action.getString("id")
                require(role == "admin") { "Somente admin pode configurar o protocolo do ar" }
                val ok = when (action.getString("type")) {
                    "beginIrLearning" -> DemoCentral.beginIrLearning(id, role)
                    "stepAcProtocol" -> DemoCentral.stepAcProtocol(id, action.getInt("direction"), role)
                    "testAcProtocol" -> DemoCentral.testAcProtocol(id, action.getInt("model"), role)
                    else -> DemoCentral.confirmAcProtocol(id, action.getString("protocol"), action.getInt("model"), role)
                }
                require(ok) { DemoCentral.learnedIrStatuses[id].orEmpty() }
            }
            "learnLastIr" -> {
                val id = action.getString("id")
                require(role == "admin") { "Somente admin pode gravar sinais de teste" }
                require(DemoCentral.learnLastIr(id, action.getLong("receivedAt"), role)) {
                    DemoCentral.learnedIrStatuses[id].orEmpty()
                }
            }
            "sendLearnedIr" -> {
                val id = action.getString("id")
                require(role == "admin") { "Somente admin pode enviar sinais de teste" }
                require(DemoCentral.sendLearnedIr(id, role)) { DemoCentral.learnedIrStatuses[id].orEmpty() }
            }
            "mode" -> { require(role == "admin") { "Somente admin pode trocar o modo" }
                if (action.optString("value") == "demo") require(action.optBoolean("acknowledgeRealDelivery")) { "Confirme que o demo pode enviar mensagens reais" }; store.liveMode = when (action.getString("value")) {
                "esp" -> true; "demo" -> false
                else -> throw IllegalArgumentException("Modo inválido")
            }; if (!store.liveMode) store.simulationRunning = true }
            "toggleRelay" -> {
                val id = action.getString("id")
                require(role == "admin") { "Somente admin pode alternar o relé manualmente" }
                require(store.liveMode && id == store.selectedDeviceId) { "Selecione um dispositivo real" }
                require(DemoCentral.canToggleTestRelay(id)) { "Estado do relé indisponível ou desatualizado" }
                DemoCentral.toggleTestRelay(id)
            }
            "setAcPower" -> {
                val id = action.getString("id")
                require(DemoCentral.can(role, "air")) { "Seu perfil não pode controlar o ar" }
                require(store.liveMode && id == store.selectedDeviceId) { "Selecione um dispositivo real" }
                require(DemoCentral.canControlAc(id)) { "Emissão IR indisponível ou aguardando confirmação" }
                DemoCentral.sendTestAc(id, action.getBoolean("power"))
            }
            "setAcTemperature" -> {
                val id = action.getString("id")
                require(DemoCentral.can(role, "air")) { "Seu perfil não pode controlar o ar" }
                require(store.liveMode && id == store.selectedDeviceId) { "Selecione um dispositivo real" }
                require(DemoCentral.canControlAc(id)) { "Emissão IR indisponível ou aguardando confirmação" }
                DemoCentral.sendTestAc(id, true, action.getInt("temperature"))
            }
            "selectedDevice" -> {
                val id = action.getString("value")
                store.selectEnvironment(id)
            }
            "openDoor" -> {
                val id = action.getString("id")
                require(id == store.selectedDeviceId) { "Selecione a sala antes de abrir a porta" }
                DemoCentral.openRoomDoor(id, role, actor?.id ?: DemoCentral.currentUserId, actor?.name ?: DemoCentral.currentUserName)
            }
            "closeDoor" -> {
                val id = action.getString("id")
                require(id == store.selectedDeviceId) { "Selecione a sala antes de atualizar a porta" }
                DemoCentral.closeRoomDoor(id, role, actor?.id ?: DemoCentral.currentUserId, actor?.name ?: DemoCentral.currentUserName)
            }
            "saveAcSchedule" -> {
                val id = action.getString("id")
                require(id == store.selectedDeviceId) { "Selecione a sala antes de agendar" }
                val daysArray = action.getJSONArray("days")
                val days = (0 until daysArray.length()).map { daysArray.getInt(it) }.toSet()
                DemoCentral.saveSchedule(AcSchedule(action.optString("scheduleId").ifBlank { UUID.randomUUID().toString() },
                    id, days, action.getString("start"), action.getString("end")), role)
            }
            "removeAcSchedule" -> DemoCentral.removeSchedule(action.getString("scheduleId"), role)
            "saveEnvironment" -> {
                require(role == "admin") { "Somente admin pode cadastrar salas" }
                val profile = action.getJSONObject("environment")
                require(profile.has("doorType") && profile.has("guardStaffId")) {
                    "Informe o tipo de porta e o staff responsável"
                }
                val limits = profile.getJSONObject("limits")
                fun number(key: String) = limits.optDouble(key, Double.NaN).toFloat()
                val environment = EnvironmentProfile(
                    deviceId = profile.optString("id"), name = profile.optString("name").trim(),
                    icon = profile.optString("icon"),
                    temperatureMin = number("temperatureMin"), temperatureMax = number("temperatureMax"),
                    humidityMin = number("humidityMin"), humidityMax = number("humidityMax"),
                    favorite = profile.optBoolean("favorite", store.currentEnvironments[profile.optString("id")]?.favorite ?: false),
                    isTestPoint = profile.optBoolean("isTestPoint",
                        store.currentEnvironments[profile.optString("id")]?.isTestPoint
                            ?: profile.optString("id") == EnvironmentProfile.TEST_POINT_ID),
                    doorType = profile.optString("doorType",
                        store.currentEnvironments[profile.optString("id")]?.doorType ?: "electric"),
                    guardStaffId = profile.optString("guardStaffId",
                        store.currentEnvironments[profile.optString("id")]?.guardStaffId.orEmpty()),
                    doorState = profile.optString("doorState",
                        store.currentEnvironments[profile.optString("id")]?.doorState ?: "closed"),
                    doorStateAt = profile.optLong("doorStateAt",
                        store.currentEnvironments[profile.optString("id")]?.doorStateAt ?: 0L))
                require(DemoCentral.webUsers?.users?.any {
                    it.id == environment.guardStaffId && it.role == "staff" && it.active && it.phone.isNotBlank()
                } == true) {
                    "Atribua um usuário staff ativo com contato WhatsApp"
                }
                if (store.liveMode) store.saveEnvironment(environment) else store.saveDemoEnvironment(environment)
            }
            "removeEnvironment" -> {
                require(role == "admin") { "Somente admin pode remover salas" }
                val id = action.getString("id")
                store.removeEnvironment(id)
            }
            "favoriteEnvironment" -> {
                require(role == "admin") { "Somente admin pode editar salas" }
                val id = action.getString("id")
                val old = store.currentEnvironments[id] ?: throw IllegalArgumentException("Ambiente desconhecido")
                if (store.liveMode) store.saveEnvironment(old.copy(favorite = action.getBoolean("value")))
                else store.saveDemoEnvironment(old.copy(favorite = action.getBoolean("value")))
            }
            "simulateAlert" -> { require(role == "admin"); store.simulateAlert(metric(action.getString("metric"))) }
            "testAlert" -> { require(role == "admin"); DemoCentral.sendTest(store.simulateAlert(metric(action.getString("metric")))) }
            "setDemoReading" -> { require(role == "admin")
                store.setDemoReading(action.getString("id"), action.getDouble("temperature").toFloat(),
                    action.getDouble("humidity").toFloat()) }
            "deliverySettings" -> {
                require(role == "admin") { "Somente admin pode alterar integrações" }
                val settings = DeliverySettings(context)
                val host = action.optString("smtpHost").trim(); val user = action.optString("smtpUser").trim()
                val from = action.optString("smtpFrom").trim(); val bridge = action.optString("bridgeUrl").trim()
                require(host.matches(Regex("[A-Za-z0-9.-]{0,253}")) && !user.contains('\n') &&
                    (from.isEmpty() || DeliverySettings.validEmail(from))) { "SMTP inválido" }
                settings.bridgeUrl = bridge
                settings.smtpHost = host; settings.smtpUser = user; settings.smtpFrom = from
                action.optString("smtpPassword").takeIf { it.isNotBlank() }?.let { settings.smtpPassword = it }
                action.optString("bridgeToken").takeIf { it.isNotBlank() }?.let { settings.bridgeToken = it }
            }
            "resolveAlert" -> { require(role == "admin"); store.resolveAlert(action.getString("id")) }
            "addContact" -> {
                require(role == "admin")
                val name = action.getString("name").trim()
                require(name.isNotEmpty() && name.length <= 60) { "Nome inválido" }
                store.addContact(name, action.optString("role").take(60))
            }
            "contactActive" -> {
                require(role == "admin")
                val old = contact(action.getString("id"))
                store.updateContact(old.copy(active = action.getBoolean("value")))
            }
            "contactDestination" -> {
                require(role == "admin")
                val old = contact(action.getString("id"))
                store.updateContact(old.copy(phone = action.optString("phone").trim(),
                    email = action.optString("email").trim()))
            }
            "contactItem" -> {
                require(role == "admin")
                val old = contact(action.getString("id"))
                val value = action.getString("value")
                when (action.getString("group")) {
                    "metrics" -> {
                        val metric = metric(value)
                        store.updateContact(old.copy(metrics = if (metric in old.metrics) old.metrics - metric else old.metrics + metric))
                    }
                    "channels" -> {
                        val channel = channel(value)
                        store.updateContact(old.copy(channels = if (channel in old.channels) old.channels - channel else old.channels + channel))
                    }
                    else -> throw IllegalArgumentException("Filtro inválido")
                }
            }
            "running" -> { require(role == "admin" && !store.liveMode); store.simulationRunning = action.getBoolean("value") }
            "offline" -> { require(role == "admin" && !store.liveMode); if (store.offlineDemo != action.getBoolean("value")) store.simulateDisconnection() }
            "channel" -> {
                require(role == "admin")
                val channel = channel(action.getString("channel"))
                val enabled = action.getBoolean("value")
                if (enabled && channel !in store.enabledChannels) store.enabledChannels.add(channel)
                if (!enabled) store.enabledChannels.remove(channel)
            }
            "limit" -> {
                require(role == "admin" && !store.liveMode)
                val value = action.getDouble("value").toFloat()
                when (action.getString("key")) {
                    "temperature" -> { require(value in 20f..35f); store.temperatureLimit = value }
                    "humidity" -> { require(value in 40f..90f); store.humidityLimit = value }
                    else -> throw IllegalArgumentException("Limite inválido")
                }
            }
            else -> throw IllegalArgumentException("Ação desconhecida")
        }
    }

    private fun metric(value: String) = Metric.entries.firstOrNull { it.name.equals(value, true) }
        ?: throw IllegalArgumentException("Variável inválida")
    private fun channel(value: String) = Channel.entries.firstOrNull { it.name.equals(value, true) }
        ?: throw IllegalArgumentException("Canal inválido")
    private fun contact(id: String) = store.contacts.firstOrNull { it.id == id }
        ?: throw IllegalArgumentException("Perfil não encontrado")
    private fun deliveryStatus(event: AlertEvent, contact: DemoContact, channel: Channel): JSONObject? =
        DemoCentral.deliveryStatus(event.id, contact.id, channel)?.let { status -> JSONObject()
            .put("eventId", event.id).put("contactId", contact.id)
            .put("channel", channel.name.lowercase(Locale.ROOT)).put("status", status)
            .put("destination", DemoCentral.deliveryDestination(event.id, contact.id, channel).orEmpty()) }
}
