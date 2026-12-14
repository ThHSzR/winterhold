package br.eng.thsouza.winterhold

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal data class WebUser(
    val id: String,
    val name: String,
    val username: String,
    val password: String,
    val role: String,
    val phone: String = "",
    val active: Boolean = true
)

/** Prototype-only accounts stored as a small JSON document on the Android device. */
internal class WebAccessUsers(context: Context) {
    private val prefs = context.getSharedPreferences("web_access_prototype", Context.MODE_PRIVATE)
    val users = mutableStateListOf<WebUser>()
    private val sessions = mutableMapOf<String, String>()

    init {
        users += WebUser(ADMIN_ID, "Administrador", "admin", "admin", "admin")
        val saved = JSONArray(prefs.getString("users_json", "[]"))
        repeat(saved.length()) { index ->
            val item = saved.getJSONObject(index)
            val user = WebUser(
                item.getString("id"), item.getString("name"), item.getString("username"),
                item.getString("password"), item.getString("role"), item.optString("phone"),
                item.optBoolean("active", true)
            )
            if (user.username != "admin" && user.id != ADMIN_ID) users += user
        }
        if (!prefs.getBoolean(DEMO_ACCOUNTS_SEEDED, false)) {
            var changed = false
            demoAccounts.forEach { account ->
                val existing = users.firstOrNull { it.username == account.username }
                if (existing == null) {
                    users += account
                    changed = true
                } else if (existing.role != account.role || existing.password != account.password || !existing.active) {
                    var login = "${account.username}_demo"
                    var suffix = 2
                    while (users.any { it.username == login }) login = "${account.username}_demo${suffix++}"
                    users += account.copy(id = UUID.randomUUID().toString(), username = login,
                        name = "${account.name} (alternativo)")
                    changed = true
                }
            }
            if (changed) persist()
            check(prefs.edit().putBoolean(DEMO_ACCOUNTS_SEEDED, true).commit()) {
                "Não foi possível registrar a inicialização das contas de demonstração"
            }
        }
    }

    private fun persist() {
        val savedUsers = users.filter { it.id != ADMIN_ID }.map { user ->
            JSONObject().put("id", user.id).put("name", user.name).put("username", user.username)
                .put("password", user.password).put("role", user.role).put("phone", user.phone)
                .put("active", user.active)
        }
        check(prefs.edit().putString("users_json", JSONArray(savedUsers).toString()).commit()) {
            "Não foi possível salvar usuários"
        }
    }

    private fun validateIdentity(name: String, username: String) {
        require(name.trim().length in 1..60) { "Nome inválido" }
        require(username.matches(Regex("[a-z0-9_.-]{3,40}")) && username != "admin") {
            "Login inválido ou reservado"
        }
    }

    private fun validateRole(role: String) {
        require(role in setOf("student", "professor", "staff")) { "Perfil inválido" }
    }

    private fun validatePhone(phone: String) {
        require(phone.isEmpty() || phone.matches(Regex("\\+[1-9][0-9]{7,14}"))) {
            "Telefone deve usar formato internacional +55…"
        }
    }

    @Synchronized fun add(
        name: String,
        login: String,
        password: String,
        role: String = "student",
        phone: String = ""
    ): WebUser {
        validateIdentity(name.trim(), login.trim().lowercase())
        validateRole(role)
        validatePhone(phone.trim())
        require(role != "staff" || phone.isNotBlank()) { "Usuário staff precisa de WhatsApp" }
        require(password.length in 1..128) { "Senha obrigatória (até 128 caracteres)" }
        require(users.size < 36 && users.none { it.username == login.trim().lowercase() }) {
            "Login duplicado ou limite de usuários atingido"
        }
        return WebUser(UUID.randomUUID().toString(), name.trim(), login.trim().lowercase(),
            password, role, phone.trim()).also { users += it; persist() }
    }

    @Synchronized fun edit(
        id: String,
        name: String,
        login: String,
        role: String = users.firstOrNull { it.id == id }?.role ?: "student",
        phone: String = users.firstOrNull { it.id == id }?.phone.orEmpty(),
        password: String? = null
    ) {
        require(id != ADMIN_ID) { "O administrador fixo não pode ser alterado" }
        val index = users.indexOfFirst { it.id == id }
        require(index >= 0) { "Usuário desconhecido" }
        validateIdentity(name.trim(), login.trim().lowercase())
        validateRole(role)
        validatePhone(phone.trim())
        require(role != "staff" || phone.isNotBlank()) { "Usuário staff precisa de WhatsApp" }
        require(users.none { it.id != id && it.username == login.trim().lowercase() }) {
            "Login duplicado"
        }
        if (password != null) require(password.length in 1..128) { "Senha inválida" }
        users[index] = users[index].copy(
            name = name.trim(), username = login.trim().lowercase(), role = role,
            phone = phone.trim(), password = password ?: users[index].password
        )
        revoke(id)
        persist()
    }

    @Synchronized fun setActive(id: String, active: Boolean) {
        require(id != ADMIN_ID) { "O administrador fixo não pode ser desativado" }
        val index = users.indexOfFirst { it.id == id }
        require(index >= 0) { "Usuário desconhecido" }
        users[index] = users[index].copy(active = active)
        revoke(id)
        persist()
    }

    @Synchronized fun delete(id: String) {
        require(id != ADMIN_ID) { "O administrador fixo não pode ser excluído" }
        val user = users.firstOrNull { it.id == id } ?: throw IllegalArgumentException("Usuário desconhecido")
        users.remove(user)
        revoke(id)
        persist()
    }

    @Synchronized fun login(login: String, password: String, peer: String): Pair<Int, String?> {
        @Suppress("UNUSED_VARIABLE") val sourceAddress = peer
        val user = users.firstOrNull { it.username == login.trim().lowercase() }
        if (user == null || !user.active || user.password != password) return 401 to null
        val token = UUID.randomUUID().toString()
        sessions[token] = user.id
        return 200 to token
    }

    @Synchronized fun acceptsSession(token: String): Boolean =
        sessions[token]?.let { id -> users.any { it.id == id && it.active } } == true

    @Synchronized fun roleForSession(token: String): String? =
        sessions[token]?.let { id -> users.firstOrNull { it.id == id && it.active }?.role }

    @Synchronized fun userForSession(token: String): WebUser? =
        sessions[token]?.let { id -> users.firstOrNull { it.id == id && it.active } }

    @Synchronized fun logout(token: String) {
        sessions.remove(token)
    }

    @Synchronized fun revoke(id: String) {
        sessions.entries.removeAll { it.value == id }
    }

    companion object {
        private const val ADMIN_ID = "prototype-admin"
        private const val DEMO_ACCOUNTS_SEEDED = "role_demo_accounts_seeded"
        private val demoAccounts = listOf(
            WebUser("prototype-student", "Aluno (demonstração)", "aluno", "aluno", "student"),
            WebUser("prototype-professor", "Professor (demonstração)", "professor", "professor", "professor"),
            WebUser("prototype-staff", "Staff (demonstração)", "staff", "staff", "staff")
        )
    }
}
