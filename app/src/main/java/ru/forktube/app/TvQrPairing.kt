package ru.forktube.app

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import ru.forktube.core.ForkTubeColors
import ru.forktube.core.LocalPlatformAccent
import ru.forktube.core.VideoPlatform
import ru.forktube.core.WebViewCookieJar
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.SecureRandom

data class QrPairRequest(
    val host: String,
    val port: Int,
    val token: String,
    val platform: VideoPlatform
)

/**
 * Ephemeral LAN QR pairing between Phone ForkTube and Android TV ForkTube.
 * - Clear statuses: "Ожидание…", "Подключено", "Сессия передана", "Время истекло — обновить QR".
 * - One-time 128-bit random token checked in constant time; zero secrets logged.
 */
object TvQrPairing {
    fun generateQrBitmap(content: String, sizePx: Int = 512): Bitmap? = runCatching {
        val hints = mapOf(
            EncodeHintType.MARGIN to 1,
            EncodeHintType.CHARACTER_SET to "UTF-8"
        )
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        for (x in 0 until sizePx) {
            for (y in 0 until sizePx) {
                bmp.setPixel(x, y, if (matrix.get(x, y)) Color.BLACK else Color.WHITE)
            }
        }
        bmp
    }.getOrNull()

    fun parsePairUri(rawUri: String): QrPairRequest? = runCatching {
        val uri = Uri.parse(rawUri)
        if (uri.scheme != "forktube" || uri.host != "pair") return@runCatching null
        val host = uri.getQueryParameter("host")?.takeIf { it.isNotBlank() } ?: return@runCatching null
        val port = uri.getQueryParameter("port")?.toIntOrNull()?.takeIf { it in 1024..65535 } ?: return@runCatching null
        val token = uri.getQueryParameter("token")?.takeIf { it.length >= 16 } ?: return@runCatching null
        val platform = VideoPlatform.fromStorage(uri.getQueryParameter("platform"))
        QrPairRequest(host, port, token, platform)
    }.getOrNull()

    fun findLocalIpv4(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces()?.toList()?.forEach { iface ->
            if (!iface.isUp || iface.isLoopback) return@forEach
            iface.inetAddresses?.toList()?.forEach { addr ->
                if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                    return@runCatching addr.hostAddress
                }
            }
        }
        null
    }.getOrNull()

    fun generateOneTimeToken(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    suspend fun pushSessionToTv(request: QrPairRequest): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cookies = WebViewCookieJar.exportPlatformCookies(request.platform)
            if (cookies.isEmpty() && WebViewCookieJar.getRuTubeBearerToken().isBlank()) {
                error("Сначала войдите в ${request.platform.displayName} на телефоне")
            }
            val payload = JSONObject()
                .put("token", request.token)
                .put("platform", request.platform.storageValue)
                .put("cookies", JSONArray(cookies))
                .apply {
                    if (request.platform == VideoPlatform.RUTUBE) {
                        val rt = WebViewCookieJar.getRuTubeBearerToken()
                        if (rt.isNotBlank()) put("rtBearer", rt)
                    }
                }
                .toString()
                .toByteArray(Charsets.UTF_8)

            Socket(request.host, request.port).use { socket ->
                socket.soTimeout = 6000
                val out = socket.getOutputStream()
                val header = buildString {
                    append("POST /pair HTTP/1.1\r\n")
                    append("Host: ${request.host}:${request.port}\r\n")
                    append("Content-Type: application/json; charset=utf-8\r\n")
                    append("Content-Length: ${payload.size}\r\n")
                    append("Connection: close\r\n\r\n")
                }.toByteArray(Charsets.UTF_8)
                out.write(header)
                out.write(payload)
                out.flush()

                val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
                val statusLine = reader.readLine().orEmpty()
                if (!statusLine.contains("200")) {
                    error("ТВ отклонил запрос ($statusLine)")
                }
            }
        }
    }
}

@Composable
fun TvQrLoginDialog(
    platform: VideoPlatform,
    onPaired: () -> Unit,
    onOpenWebLogin: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val accent = LocalPlatformAccent.current
    var attemptSeed by remember { mutableIntStateOf(0) }
    var statusText by remember { mutableStateOf("Ожидание…") }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var localError by remember { mutableStateOf<String?>(null) }
    var isExpired by remember { mutableStateOf(false) }
    var displayHint by remember { mutableStateOf("") }

    DisposableEffect(platform, attemptSeed) {
        statusText = "Ожидание…"
        localError = null
        isExpired = false
        qrBitmap = null

        var closed = false
        var serverSocket: ServerSocket? = null
        val mainHandler = Handler(Looper.getMainLooper())
        val thread = Thread {
            try {
                val ip = TvQrPairing.findLocalIpv4()
                if (ip == null) {
                    mainHandler.post {
                        localError = "Нет подключения к локальной Wi-Fi сети. Проверьте сеть или используйте обычный вход."
                    }
                    return@Thread
                }
                val token = TvQrPairing.generateOneTimeToken()
                val ss = ServerSocket(0)
                ss.soTimeout = 180_000 // 3 min pairing window
                serverSocket = ss
                val port = ss.localPort
                val pairUri = "forktube://pair?host=$ip&port=$port&token=$token&platform=${platform.storageValue}"
                val bmp = TvQrPairing.generateQrBitmap(pairUri, 520)
                mainHandler.post {
                    displayHint = "$ip:$port"
                    qrBitmap = bmp
                }

                while (!closed && !ss.isClosed) {
                    val client = try {
                        ss.accept()
                    } catch (_: SocketTimeoutException) {
                        if (!closed) {
                            mainHandler.post {
                                isExpired = true
                                statusText = "Время истекло — обновить QR"
                            }
                        }
                        break
                    } catch (_: Exception) {
                        break
                    }

                    mainHandler.post { statusText = "Подключено" }

                    client.use { sock ->
                        sock.soTimeout = 6000
                        val input = sock.getInputStream()
                        val out = sock.getOutputStream()
                        var contentLength = 0
                        val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8))
                        val requestLine = reader.readLine().orEmpty()
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                            if (line.startsWith("Content-Length:", ignoreCase = true)) {
                                contentLength = line.substringAfter(':').trim().toIntOrNull() ?: 0
                            }
                        }

                        if (!requestLine.startsWith("POST /pair")) {
                            val html = "<html><body style='background:#0D0E10;color:#F0F1F3;font-family:sans-serif;text-align:center;padding:40px'><h2>ForkTube TV</h2><p>Отсканируйте QR-код на телефоне с установленным ForkTube.</p></body></html>"
                            val body = html.toByteArray(Charsets.UTF_8)
                            out.write("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                            out.write(body)
                            out.flush()
                            mainHandler.post { statusText = "Ожидание…" }
                            return@use
                        }

                        if (contentLength <= 0 || contentLength > 65_536) {
                            out.write("HTTP/1.1 400 Bad Request\r\nConnection: close\r\n\r\n".toByteArray())
                            out.flush()
                            mainHandler.post { statusText = "Ожидание…" }
                            return@use
                        }

                        val buf = CharArray(contentLength)
                        var readTotal = 0
                        while (readTotal < contentLength) {
                            val n = reader.read(buf, readTotal, contentLength - readTotal)
                            if (n <= 0) break
                            readTotal += n
                        }
                        val json = runCatching { JSONObject(String(buf, 0, readTotal)) }.getOrNull()
                        val sentToken = json?.optString("token").orEmpty()
                        val okToken = MessageDigest.isEqual(
                            sentToken.toByteArray(Charsets.UTF_8),
                            token.toByteArray(Charsets.UTF_8)
                        )
                        if (!okToken || json == null) {
                            out.write("HTTP/1.1 403 Forbidden\r\nConnection: close\r\n\r\n".toByteArray())
                            out.flush()
                            mainHandler.post { localError = "Неверный одноразовый токен — обновите QR" }
                            return@use
                        }

                        val arr = json.optJSONArray("cookies")
                        val cookies = buildList {
                            if (arr != null) {
                                for (i in 0 until arr.length()) {
                                    val c = arr.optString(i)
                                    if (c.contains('=')) add(c)
                                }
                            }
                        }
                        val rtBearer = json.optString("rtBearer")
                        val targetPlatform = VideoPlatform.fromStorage(json.optString("platform"))

                        WebViewCookieJar.importPlatformCookies(targetPlatform, cookies)
                        if (targetPlatform == VideoPlatform.RUTUBE && rtBearer.isNotBlank()) {
                            WebViewCookieJar.setRuTubeBearerToken(context, rtBearer)
                        }

                        val okBody = "{\"ok\":true}".toByteArray(Charsets.UTF_8)
                        out.write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${okBody.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        out.write(okBody)
                        out.flush()

                        closed = true
                        mainHandler.post {
                            statusText = "Сессия передана"
                            mainHandler.postDelayed({ onPaired() }, 450L)
                        }
                    }
                }
            } catch (e: Exception) {
                if (!closed) {
                    mainHandler.post {
                        localError = "Ошибка сети QR-сервера: ${e.localizedMessage ?: "неизвестно"}"
                    }
                }
            } finally {
                runCatching { serverSocket?.close() }
            }
        }
        thread.isDaemon = true
        thread.start()

        onDispose {
            closed = true
            runCatching { serverSocket?.close() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.84f)),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = ForkTubeColors.Surface,
            border = BorderStroke(1.dp, ForkTubeColors.Border),
            modifier = Modifier.widthIn(min = 420.dp, max = 640.dp).padding(24.dp)
        ) {
            Column(
                modifier = Modifier.padding(26.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.QrCode2, null, tint = accent, modifier = Modifier.size(24.dp))
                        Text(
                            "Вход в ${platform.displayName} по QR",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = ForkTubeColors.TextPrimary
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, "Закрыть", tint = ForkTubeColors.TextSecondary)
                    }
                }

                when {
                    localError != null -> {
                        Text(localError!!, color = accent, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                    }
                    qrBitmap != null -> {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = androidx.compose.ui.graphics.Color.White
                        ) {
                            Image(
                                bitmap = qrBitmap!!.asImageBitmap(),
                                contentDescription = "QR-код для входа",
                                modifier = Modifier.size(220.dp).padding(10.dp)
                            )
                        }
                        Text(
                            text = "1. Войдите в ${platform.displayName} на телефоне в ForkTube\n2. Наведите камеру телефона на этот QR-код\n3. Подтвердите передачу входа по Wi-Fi ($displayHint)",
                            style = MaterialTheme.typography.bodySmall,
                            color = ForkTubeColors.TextSecondary,
                            textAlign = TextAlign.Center
                        )
                        Text(statusText, style = MaterialTheme.typography.labelLarge, color = accent)
                    }
                    else -> {
                        CircularProgressIndicator(color = accent, modifier = Modifier.size(32.dp))
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (isExpired || localError != null) {
                        Button(
                            onClick = { attemptSeed++ },
                            shape = RoundedCornerShape(9.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = androidx.compose.ui.graphics.Color.White)
                        ) {
                            Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Обновить QR")
                        }
                    }
                    OutlinedButton(
                        onClick = onOpenWebLogin,
                        shape = RoundedCornerShape(9.dp),
                        border = BorderStroke(1.dp, ForkTubeColors.Border)
                    ) {
                        Text("Обычный вход", color = ForkTubeColors.TextPrimary)
                    }
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(9.dp),
                        border = BorderStroke(1.dp, ForkTubeColors.Border)
                    ) {
                        Text("Отмена", color = ForkTubeColors.TextSecondary)
                    }
                }
            }
        }
    }
}
