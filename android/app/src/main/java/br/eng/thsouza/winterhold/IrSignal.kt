package br.eng.thsouza.winterhold

import org.json.JSONObject

/** Keep value/state explicit: leading zeroes in AC state bytes must survive learning. */
internal data class IrSignal(
    val deviceId: String,
    val protocol: String,
    val bits: Int,
    val code: String,
    val repeat: Boolean,
    val receivedAt: Long,
    val isState: Boolean = !code.startsWith("0x", ignoreCase = true),
    val overflow: Boolean = false,
    val acRemote: AcRemoteProfile? = null
) {
    val replayProblem: String? get() {
        if (!deviceId.matches(Regex("[A-Za-z0-9_-]{1,40}"))) return "Dispositivo inválido."
        if (protocol == "UNKNOWN" || !protocol.matches(Regex("[A-Z][A-Z0-9_]{0,39}")))
            return "Protocolo não reconhecido; este sinal não pode ser replicado."
        if (overflow) return "Captura incompleta. Aponte o controle e pressione novamente."
        if (repeat) return "Solte o botão e pressione novamente para receber um comando completo."
        if (bits !in 1..1024 || receivedAt < 0) return "Tamanho ou horário do sinal inválido."
        if (isState) {
            if (!code.matches(Regex("[0-9A-Fa-f]+")) || bits % 8 != 0 || code.length != bits / 4)
                return "Estado IR incompleto ou inválido."
        } else {
            if (!code.matches(Regex("0[xX][0-9A-Fa-f]{1,16}")) || bits > 64)
                return "Valor IR inválido."
            val value = code.substring(2).toULongOrNull(16) ?: return "Valor IR inválido."
            if (bits < 64 && value shr bits != 0uL) return "Valor IR maior que o tamanho informado."
            if (protocol == "COOLIX" && bits != 24) return "COOLIX exige um comando de 24 bits."
        }
        return null
    }

    fun command(): JSONObject {
        require(replayProblem == null) { replayProblem.orEmpty() }
        return JSONObject().put("protocol", protocol).put("bits", bits)
            .put(if (isState) "state" else "value", code).put("repeat", 0)
    }

    fun json(): JSONObject = JSONObject().put("deviceId", deviceId)
        .put("protocol", protocol).put("bits", bits).put("code", code)
        .put("repeat", repeat).put("receivedAt", receivedAt)
        .put("isState", isState).put("overflow", overflow)
        .put("ac", acRemote?.json() ?: JSONObject.NULL)
        .put("replayable", replayProblem == null)
        .put("replayProblem", replayProblem ?: JSONObject.NULL)

    companion object {
        fun fromJson(json: JSONObject): IrSignal = IrSignal(
            json.getString("deviceId"), json.getString("protocol"), json.getInt("bits"),
            json.getString("code"), json.getBoolean("repeat"), json.getLong("receivedAt"),
            json.getBoolean("isState"), json.optBoolean("overflow", false),
            json.optJSONObject("ac")?.let(AcRemoteProfile::fromJson)
        )
    }
}
