package com.sam.andy.proxyvpn.data

import android.content.Context
import android.content.SharedPreferences
import com.sam.andy.proxyvpn.model.AppFilterConfig
import com.sam.andy.proxyvpn.model.AppFilterMode
import com.sam.andy.proxyvpn.model.ProxyConfigState
import com.sam.andy.proxyvpn.model.ProxyEngineMode
import com.sam.andy.proxyvpn.model.ProxyProfile
import com.sam.andy.proxyvpn.model.ProxyProtocol
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import androidx.core.content.edit

/**
 * Persists proxy profiles, active engine mode, and per-app split-tunnel rules.
 */
class ProxyConfigRepository private constructor(private val store: KeyValueStore) {
    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<ProxyConfigState> = _state.asStateFlow()

    val currentState: ProxyConfigState
        get() = _state.value

    fun upsertProfile(profile: ProxyProfile, selectAfterSave: Boolean = false): ProxyProfile {
        val normalized = profile.copy(
            name = profile.name.trim().ifEmpty { profile.endpoint },
            host = profile.host.trim(),
            bypassHosts = profile.bypassHosts
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct(),
            forwardTargets = profile.forwardTargets
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct(),
            updatedAt = System.currentTimeMillis(),
        )
        updateAndPersist { current ->
            val exists = current.profiles.any { it.id == normalized.id }
            val updatedProfiles = if (exists) {
                current.profiles.map { if (it.id == normalized.id) normalized else it }
            } else {
                listOf(normalized) + current.profiles
            }
            val currentSelectionValid = current.selectedProfileId != null &&
                updatedProfiles.any { it.id == current.selectedProfileId }
            val nextSelected = when {
                selectAfterSave -> normalized.id
                currentSelectionValid -> current.selectedProfileId
                else -> normalized.id
            }
            current.copy(
                profiles = updatedProfiles,
                selectedProfileId = nextSelected,
            )
        }
        return normalized
    }

    fun reorderProfiles(orderedIds: List<String>) {
        updateAndPersist { current ->
            if (current.profiles.size <= 1) return@updateAndPersist current
            val byId = current.profiles.associateBy { it.id }
            val seen = HashSet<String>(current.profiles.size)
            val reordered = buildList(current.profiles.size) {
                for (id in orderedIds) {
                    val profile = byId[id]
                    if (profile != null && seen.add(id)) {
                        add(profile)
                    }
                }
                for (profile in current.profiles) {
                    if (seen.add(profile.id)) {
                        add(profile)
                    }
                }
            }
            if (reordered == current.profiles) {
                current
            } else {
                current.copy(profiles = reordered)
            }
        }
    }

    fun deleteProfile(profileId: String) {
        updateAndPersist { current ->
            val updated = current.profiles.filterNot { it.id == profileId }
            val nextSelected = if (current.selectedProfileId == profileId) {
                updated.firstOrNull()?.id
            } else {
                current.selectedProfileId
            }
            current.copy(
                profiles = updated,
                selectedProfileId = nextSelected,
            )
        }
    }

    fun selectProfile(profileId: String) {
        updateAndPersist { current ->
            if (current.profiles.none { it.id == profileId }) {
                current
            } else {
                current.copy(selectedProfileId = profileId)
            }
        }
    }

    fun setEngineMode(mode: ProxyEngineMode) {
        updateAndPersist { current ->
            current.copy(engineMode = mode)
        }
    }

    fun setAppFilterMode(mode: AppFilterMode) {
        updateAndPersist { current ->
            current.copy(appFilter = current.appFilter.copy(mode = mode))
        }
    }

    fun togglePackageSelection(packageName: String) {
        updateAndPersist { current ->
            val existing = current.appFilter.selectedPackages
            val next = if (packageName in existing) {
                existing - packageName
            } else {
                existing + packageName
            }
            current.copy(appFilter = current.appFilter.copy(selectedPackages = next))
        }
    }

    fun setSelectedPackages(packages: Set<String>) {
        updateAndPersist { current ->
            current.copy(appFilter = current.appFilter.copy(selectedPackages = packages))
        }
    }

    private fun updateAndPersist(transform: (ProxyConfigState) -> ProxyConfigState) {
        var latest: ProxyConfigState? = null
        _state.update { current ->
            val next = transform(current)
            latest = next
            next
        }
        latest?.let { stateToSave ->
            store.putString(KEY_CONFIG_JSON, ProxyConfigCodec.encode(stateToSave))
        }
    }

    private fun loadInitialState(): ProxyConfigState {
        val raw = store.getString(KEY_CONFIG_JSON)
        if (!raw.isNullOrBlank()) {
            ProxyConfigCodec.decode(raw)?.let { return it }
        }
        // Provide helpful starter templates on first launch so the user can edit or connect quickly.
        val defaultProxyman = ProxyProfile(
            id = "preset-adb-reverse-9090",
            name = "adb-reverse-9090",
            host = "127.0.0.1",
            port = 9090,
            protocol = ProxyProtocol.HTTP,
            bypassHosts = ProxyProfile.DEFAULT_BYPASS_HOSTS,
        )
        val defaultCharles = ProxyProfile(
            id = "preset-proxyMan",
            name = "http-proxy",
            host = "192.168.20.80",
            port = 9090,
            protocol = ProxyProtocol.HTTP,
            bypassHosts = ProxyProfile.DEFAULT_BYPASS_HOSTS,
        )
        val initial = ProxyConfigState(
            profiles = listOf(defaultProxyman, defaultCharles),
            selectedProfileId = defaultProxyman.id,
            engineMode = ProxyEngineMode.SYSTEM_PROXY,
            appFilter = AppFilterConfig(),
        )
        store.putString(KEY_CONFIG_JSON, ProxyConfigCodec.encode(initial))
        return initial
    }

    interface KeyValueStore {
        fun getString(key: String): String?
        fun putString(key: String, value: String)
    }

    private class SharedPrefsStore(private val prefs: SharedPreferences) : KeyValueStore {
        override fun getString(key: String): String? = prefs.getString(key, null)
        override fun putString(key: String, value: String) {
            prefs.edit { putString(key, value) }
        }
    }

    companion object {
        private const val PREFS_NAME = "proxy_vpn_config"
        private const val KEY_CONFIG_JSON = "config_json_v1"

        @Volatile
        private var instance: ProxyConfigRepository? = null

        fun getInstance(context: Context): ProxyConfigRepository {
            return instance ?: synchronized(this) {
                instance ?: ProxyConfigRepository(
                    SharedPrefsStore(
                        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    )
                ).also { instance = it }
            }
        }

        internal fun createForTest(store: KeyValueStore): ProxyConfigRepository =
            ProxyConfigRepository(store)
    }
}

/**
 * Pure-Kotlin JSON codec with zero Android framework dependencies so it is unit-testable on JVM.
 */
object ProxyConfigCodec {

    fun encode(state: ProxyConfigState): String {
        val sb = StringBuilder()
        sb.append('{')
        appendField(sb, "selectedProfileId", state.selectedProfileId)
        sb.append(',')
        appendField(sb, "engineMode", state.engineMode.name)
        sb.append(',')
        appendField(sb, "appFilterMode", state.appFilter.mode.name)
        sb.append(',')
        sb.append("\"selectedPackages\":")
        appendStringArray(sb, state.appFilter.selectedPackages.sorted())
        sb.append(',')
        sb.append("\"profiles\":[")
        state.profiles.forEachIndexed { index, profile ->
            if (index > 0) sb.append(',')
            sb.append('{')
            appendField(sb, "id", profile.id)
            sb.append(',')
            appendField(sb, "name", profile.name)
            sb.append(',')
            appendField(sb, "host", profile.host)
            sb.append(',')
            sb.append("\"port\":").append(profile.port)
            sb.append(',')
            appendField(sb, "protocol", profile.protocol.name)
            sb.append(',')
            sb.append("\"bypassHosts\":")
            appendStringArray(sb, profile.bypassHosts)
            sb.append(',')
            sb.append("\"forwardTargets\":")
            appendStringArray(sb, profile.forwardTargets)
            sb.append(',')
            sb.append("\"updatedAt\":").append(profile.updatedAt)
            sb.append('}')
        }
        sb.append(']')
        sb.append('}')
        return sb.toString()
    }

    @Suppress("UNCHECKED_CAST")
    fun decode(json: String): ProxyConfigState? {
        return runCatching {
            val root = MiniJsonParser(json).parseValue() as? Map<String, Any?> ?: return null
            val selectedProfileId = root["selectedProfileId"] as? String
            val engineMode = ProxyEngineMode.fromName(root["engineMode"] as? String)
            val appFilterMode = AppFilterMode.fromName(root["appFilterMode"] as? String)
            val selectedPackages = (root["selectedPackages"] as? List<*>)
                ?.mapNotNull { it as? String }
                ?.toSet()
                ?: emptySet()
            val profiles = (root["profiles"] as? List<*>)?.mapNotNull { item ->
                val map = item as? Map<String, Any?> ?: return@mapNotNull null
                val id = map["id"] as? String ?: return@mapNotNull null
                val host = map["host"] as? String ?: return@mapNotNull null
                val port = (map["port"] as? Number)?.toInt() ?: return@mapNotNull null
                val name = (map["name"] as? String).orEmpty().ifBlank { "$host:$port" }
                val protocol = ProxyProtocol.fromName(map["protocol"] as? String)
                val bypassHosts = (map["bypassHosts"] as? List<*>)
                    ?.mapNotNull { it as? String }
                    ?: ProxyProfile.DEFAULT_BYPASS_HOSTS
                val forwardTargets = (map["forwardTargets"] as? List<*>)
                    ?.mapNotNull { it as? String }
                    ?: emptyList()
                val updatedAt = (map["updatedAt"] as? Number)?.toLong() ?: 0L
                ProxyProfile(
                    id = id,
                    name = name,
                    host = host,
                    port = port,
                    protocol = protocol,
                    bypassHosts = bypassHosts,
                    forwardTargets = forwardTargets,
                    updatedAt = updatedAt,
                )
            } ?: emptyList()

            ProxyConfigState(
                profiles = profiles,
                selectedProfileId = selectedProfileId ?: profiles.firstOrNull()?.id,
                engineMode = engineMode,
                appFilter = AppFilterConfig(
                    mode = appFilterMode,
                    selectedPackages = selectedPackages,
                ),
            )
        }.getOrNull()
    }

    private fun appendField(sb: StringBuilder, key: String, value: String?) {
        sb.append('"').append(escapeJson(key)).append("\":")
        if (value == null) {
            sb.append("null")
        } else {
            sb.append('"').append(escapeJson(value)).append('"')
        }
    }

    private fun appendStringArray(sb: StringBuilder, values: List<String>) {
        sb.append('[')
        values.forEachIndexed { index, value ->
            if (index > 0) sb.append(',')
            sb.append('"').append(escapeJson(value)).append('"')
        }
        sb.append(']')
    }

    private fun escapeJson(value: String): String {
        val sb = StringBuilder(value.length)
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20) {
                    sb.append(String.format("\\u%04x", ch.code))
                } else {
                    sb.append(ch)
                }
            }
        }
        return sb.toString()
    }

    private class MiniJsonParser(private val input: String) {
        private var pos = 0

        fun parseValue(): Any? {
            skipWhitespace()
            if (pos >= input.length) return null
            return when (input[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't', 'f' -> parseBoolean()
                'n' -> parseNull()
                else -> parseNumber()
            }
        }

        private fun parseObject(): Map<String, Any?> {
            expect('{')
            val map = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (peek() == '}') {
                pos++
                return map
            }
            while (pos < input.length) {
                skipWhitespace()
                val key = parseString()
                skipWhitespace()
                expect(':')
                val value = parseValue()
                map[key] = value
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> throw IllegalArgumentException("Expected ',' or '}' at $pos")
                }
            }
            return map
        }

        private fun parseArray(): List<Any?> {
            expect('[')
            val list = ArrayList<Any?>()
            skipWhitespace()
            if (peek() == ']') {
                pos++
                return list
            }
            while (pos < input.length) {
                list.add(parseValue())
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> throw IllegalArgumentException("Expected ',' or ']' at $pos")
                }
            }
            return list
        }

        private fun parseString(): String {
            expect('"')
            val sb = StringBuilder()
            while (pos < input.length) {
                val ch = input[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= input.length) throw IllegalArgumentException("Unterminated escape")
                        when (val esc = input[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                val hex = input.substring(pos, pos + 4)
                                sb.append(hex.toInt(16).toChar())
                                pos += 4
                            }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            throw IllegalArgumentException("Unterminated string")
        }

        private fun parseBoolean(): Boolean {
            return if (input.startsWith("true", pos)) {
                pos += 4
                true
            } else if (input.startsWith("false", pos)) {
                pos += 5
                false
            } else {
                throw IllegalArgumentException("Invalid boolean at $pos")
            }
        }

        private fun parseNull(): Any? {
            if (input.startsWith("null", pos)) {
                pos += 4
                return null
            }
            throw IllegalArgumentException("Invalid null at $pos")
        }

        private fun parseNumber(): Number {
            val start = pos
            if (peek() == '-') pos++
            while (pos < input.length && input[pos].isDigit()) pos++
            var isDouble = false
            if (peek() == '.') {
                isDouble = true
                pos++
                while (pos < input.length && input[pos].isDigit()) pos++
            }
            if (peek() == 'e' || peek() == 'E') {
                isDouble = true
                pos++
                if (peek() == '+' || peek() == '-') pos++
                while (pos < input.length && input[pos].isDigit()) pos++
            }
            val raw = input.substring(start, pos)
            return if (isDouble) raw.toDouble() else raw.toLong()
        }

        private fun skipWhitespace() {
            while (pos < input.length && input[pos].isWhitespace()) pos++
        }

        private fun peek(): Char? = input.getOrNull(pos)

        private fun expect(ch: Char) {
            if (peek() != ch) throw IllegalArgumentException("Expected '$ch' at $pos")
            pos++
        }
    }
}
