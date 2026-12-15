package br.eng.thsouza.winterhold

import org.json.JSONObject

/** Common IRac settings. Availability comes from the firmware, never a guessed brand list. */
internal data class AcRemoteProfile(
    val protocol: String,
    val model: Int = -1,
    val power: Boolean = false,
    val temperature: Int = 25,
    val mode: Int = 1,
    val fan: Int = 0,
    val swing: Boolean = false,
    val swingHorizontal: Boolean = false,
    val turbo: Boolean = false,
    val quiet: Boolean = false
) {
    fun validated(): AcRemoteProfile = apply {
        require(protocol != "UNKNOWN" && protocol.matches(Regex("[A-Z][A-Z0-9_]{0,39}"))) { "Protocolo inválido" }
        require(model in -1..255) { "Modelo deve estar entre -1 e 255" }
        require(temperature in 16..32) { "Temperatura deve estar entre 16 e 32 °C" }
        require(mode in 0..4 && fan in 0..6) { "Modo ou ventilação inválidos" }
    }

    fun json(): JSONObject = JSONObject().put("protocol", protocol).put("model", model)
        .put("power", power).put("temperature", temperature).put("mode", mode).put("fan", fan)
        .put("swing", swing).put("swingHorizontal", swingHorizontal).put("turbo", turbo).put("quiet", quiet)

    fun command(requestId: String): JSONObject = validated().json().put("kind", "ac").put("request_id", requestId)

    companion object {
        fun fromJson(json: JSONObject): AcRemoteProfile = AcRemoteProfile(
            json.getString("protocol"), json.optInt("model", -1), json.optBoolean("power", false),
            json.optInt("temperature", 25), json.optInt("mode", 1), json.optInt("fan", 0),
            json.optBoolean("swing", false), json.optBoolean("swingHorizontal", false),
            json.optBoolean("turbo", false), json.optBoolean("quiet", false)
        ).validated()
    }
}
