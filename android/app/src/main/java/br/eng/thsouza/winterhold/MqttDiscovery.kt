package br.eng.thsouza.winterhold

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.MessageDigest
import java.util.Collections

internal object MqttDiscoveryIdentity {
    // A 15-character DNS-SD service label. Only a fingerprint is advertised, never the key.
    fun service(secret: String): String = "wh-" + MessageDigest.getInstance("SHA-256")
        .digest(("winterhold-mqtt-v1:" + secret).toByteArray(Charsets.UTF_8))
        .take(6).joinToString("") { "%02x".format(it.toInt() and 255) }
}

/** Advertising belongs to the broker, so it survives closing the activity. */
internal class MqttDiscovery(context: Context, secret: String, private val port: Int = 1883) {
    private val manager = context.getSystemService(NsdManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val type = "_${MqttDiscoveryIdentity.service(secret)}._tcp."
    private var registration: NsdManager.RegistrationListener? = null
    private var running = false
    private var unregistering = false
    private var detachRequested = false
    private var addresses = ""
    private val retry = Runnable { if (detachRequested) unregister() else register() }

    fun start() {
        running = true
        addresses = networkAddresses()
        register()
    }

    fun refresh() {
        if (!running) return
        val current = networkAddresses()
        if (current != addresses) {
            addresses = current
            unregister()
        } else if (registration == null) register()
    }

    fun stop() {
        running = false
        main.removeCallbacks(retry)
        unregister()
    }

    private fun register() {
        if (!running || registration != null || unregistering) return
        main.removeCallbacks(retry)
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {
                Log.i("WinterholdDiscovery", "Descoberta MQTT anunciada na rede local")
            }
            override fun onRegistrationFailed(info: NsdServiceInfo, code: Int) {
                main.post {
                    if (registration !== this) return@post
                    registration = null
                    unregistering = false
                    detachRequested = false
                    Log.w("WinterholdDiscovery", "Falha ao anunciar MQTT: $code")
                    if (running) main.postDelayed(retry, 10_000)
                }
            }
            override fun onServiceUnregistered(info: NsdServiceInfo) {
                main.post {
                    if (registration !== this) return@post
                    registration = null
                    unregistering = false
                    detachRequested = false
                    if (running) register()
                }
            }
            override fun onUnregistrationFailed(info: NsdServiceInfo, code: Int) {
                // Keep ownership of this registration; never create duplicate listeners.
                main.post {
                    if (registration !== this) return@post
                    unregistering = false
                    Log.w("WinterholdDiscovery", "Falha ao remover anúncio MQTT: $code")
                    main.postDelayed(retry, 10_000)
                }
            }
        }
        registration = listener
        try {
            manager.registerService(NsdServiceInfo().apply {
                serviceName = "Winterhold"
                serviceType = type
                setPort(this@MqttDiscovery.port)
                setAttribute("v", "1")
            }, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (error: RuntimeException) {
            registration = null
            Log.w("WinterholdDiscovery", "Anúncio MQTT indisponível", error)
            if (running) main.postDelayed(retry, 10_000)
        }
    }

    private fun unregister() {
        val listener = registration ?: run { if (running) register(); return }
        detachRequested = true
        if (unregistering) return
        unregistering = true
        try {
            manager.unregisterService(listener)
        } catch (error: RuntimeException) {
            unregistering = false
            Log.w("WinterholdDiscovery", "Não foi possível remover anúncio MQTT", error)
            main.postDelayed(retry, 10_000)
        }
    }

    private fun networkAddresses(): String = runCatching {
        Collections.list(NetworkInterface.getNetworkInterfaces()).flatMap { network ->
            Collections.list(network.inetAddresses).filterIsInstance<Inet4Address>()
                .filterNot { it.isLoopbackAddress }.map { "${network.name}:${it.hostAddress}" }
        }.sorted().joinToString(",")
    }.getOrDefault("")
}
