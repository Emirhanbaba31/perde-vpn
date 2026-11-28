package app.perde.vpn.core.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalTime
import java.time.format.DateTimeFormatter

class ConnectionLogStore(
    private val maxLines: Int = 200,
) {
    private val lock = Any()
    private val buffer = ArrayDeque<String>(maxLines)
    private val _logs = MutableStateFlow<List<String>>(emptyList())
    val logs: StateFlow<List<String>> = _logs.asStateFlow()

    fun log(tag: String, message: String) {
        val sanitized = redactSecrets(message)
        val timestamp = LocalTime.now().format(TIME_FORMAT)
        val entry = "[$timestamp] [$tag] $sanitized"
        synchronized(lock) {
            if (buffer.size >= maxLines) {
                buffer.removeFirst()
            }
            buffer.addLast(entry)
            _logs.value = buffer.toList()
        }
    }

    fun clear() {
        synchronized(lock) {
            buffer.clear()
            _logs.value = emptyList()
        }
    }

    companion object {
        private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")

        private val SECRET_PATTERNS = listOf(
            Regex("""(?i)(PrivateKey\s*=\s*)([^\s\r\n]+)"""),
            Regex("""(?i)(PresharedKey\s*=\s*)([^\s\r\n]+)"""),
            Regex("""(?i)(Bearer\s+)([A-Za-z0-9\-._~+/=]+)"""),
            Regex("""(?i)("(?:token|privateKey|private_key|license)"\s*:\s*")([^"]+)(")"""),
            Regex("""(?<![A-Za-z0-9+/])[A-Za-z0-9+/]{43}=(?![A-Za-z0-9+/=])"""),
        )

        fun redactSecrets(input: String): String {
            var out = input
            out = SECRET_PATTERNS[0].replace(out, "$1[REDACTED]")
            out = SECRET_PATTERNS[1].replace(out, "$1[REDACTED]")
            out = SECRET_PATTERNS[2].replace(out, "$1[REDACTED]")
            out = SECRET_PATTERNS[3].replace(out, "$1[REDACTED]$3")
            out = SECRET_PATTERNS[4].replace(out, "[REDACTED]")
            return out
        }
    }
}
