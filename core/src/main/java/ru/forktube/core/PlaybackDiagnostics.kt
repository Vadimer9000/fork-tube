package ru.forktube.core

import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class PlaybackEventStage {
    EXTRACTION,
    PLAYBACK,
    REEXTRACT
}

data class PlaybackDiagnosticEntry(
    val timestampMs: Long,
    val platform: VideoPlatform,
    val videoId: String,
    val stage: PlaybackEventStage,
    val sourceClient: String,
    val streamType: String,
    val quality: String,
    val httpCode: Int? = null,
    val playabilityStatus: String = "",
    val withAuth: Boolean = false,
    val hasSignature: Boolean = false,
    val hasNParam: Boolean = false,
    val streamHost: String = "",
    val latencyMs: Long = 0L,
    val ok: Boolean = false,
    val note: String = ""
)

/**
 * In-memory ring buffer storing the last 15 stream extraction / playback attempts.
 * Strictly sanitizes all fields: NEVER stores Cookie, SAPISIDHASH, Bearer, Authorization,
 * query tokens, or full signed media URLs.
 */
object PlaybackDiagnostics {
    const val MAX_ENTRIES = 15

    private val lock = Any()
    private val entries = ArrayDeque<PlaybackDiagnosticEntry>()

    private val secretPatterns = listOf(
        Regex("""(?i)(cookie|authorization|set-cookie|x-goog-visitor-id)\s*[:=]\s*[^\r\n;]+"""),
        Regex("""(?i)\bSAPISID(?:1P|3P)?HASH\s+[A-Za-z0-9_]+"""),
        Regex("""(?i)\bBearer\s+[A-Za-z0-9._\-]+"""),
        Regex("""(?i)([?&](?:sig|signature|lsig|s|n|pot|po_token|token|access_token|key|api_key|id_token|cookie)=)[^&\s]+"""),
        Regex("""(?i)\beyJ[A-Za-z0-9_\-]{10,}\.[A-Za-z0-9_\-]{10,}\.[A-Za-z0-9_\-]{10,}""")
    )

    fun record(entry: PlaybackDiagnosticEntry) {
        val safe = entry.copy(
            sourceClient = sanitizeText(entry.sourceClient).take(48),
            streamType = sanitizeText(entry.streamType).take(24),
            quality = sanitizeText(entry.quality).take(24),
            playabilityStatus = sanitizeText(entry.playabilityStatus).take(36),
            streamHost = sanitizeHost(entry.streamHost),
            note = sanitizeText(entry.note).take(160)
        )
        synchronized(lock) {
            entries.addFirst(safe)
            while (entries.size > MAX_ENTRIES) {
                entries.removeLast()
            }
        }
    }

    fun snapshot(): List<PlaybackDiagnosticEntry> = synchronized(lock) {
        entries.toList()
    }

    fun clear() {
        synchronized(lock) { entries.clear() }
    }

    fun sanitizeHost(rawUrlOrHost: String): String {
        val trimmed = rawUrlOrHost.trim()
        if (trimmed.isEmpty()) return ""
        return runCatching {
            val withScheme = if (trimmed.contains("://")) trimmed else "https://$trimmed"
            val host = URI(withScheme).host.orEmpty()
            host.take(80)
        }.getOrElse {
            trimmed.substringBefore('?').substringBefore('#').substringAfter("://").substringBefore('/').take(80)
        }
    }

    fun sanitizeText(raw: String): String {
        if (raw.isBlank()) return ""
        var out = raw
        secretPatterns.forEachIndexed { idx, rx ->
            out = when (idx) {
                3 -> rx.replace(out) { "${it.groupValues[1]}[redacted]" }
                else -> rx.replace(out, "[redacted]")
            }
        }
        return out.trim()
    }

    fun formatReport(entriesList: List<PlaybackDiagnosticEntry> = snapshot()): String {
        if (entriesList.isEmpty()) return "ForkTube Diagnostics: записей пока нет."
        val df = SimpleDateFormat("HH:mm:ss", Locale.US)
        return buildString {
            appendLine("ForkTube Playback Diagnostics (последние ${entriesList.size}):")
            entriesList.forEachIndexed { i, e ->
                val ts = df.format(Date(e.timestampMs))
                val state = if (e.ok) "OK" else "ERR"
                appendLine("#${i + 1} [$ts] $state ${e.stage} ${e.platform.displayName} id=${e.videoId}")
                append("  client=${e.sourceClient.ifBlank { "-" }}")
                append(" type=${e.streamType.ifBlank { "-" }}")
                append(" q=${e.quality.ifBlank { "-" }}")
                append(" auth=${e.withAuth}")
                append(" sig=${e.hasSignature}")
                append(" n=${e.hasNParam}")
                if (e.httpCode != null) append(" http=${e.httpCode}")
                if (e.playabilityStatus.isNotBlank()) append(" status=${e.playabilityStatus}")
                if (e.streamHost.isNotBlank()) append(" host=${e.streamHost}")
                append(" ${e.latencyMs}ms")
                appendLine()
                if (e.note.isNotBlank()) {
                    appendLine("  note=${e.note}")
                }
            }
        }.trimEnd()
    }
}
