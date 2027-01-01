package com.lvdoutts.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.Executors

class HttpTtsServerService : Service() {

    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private val workerPool = Executors.newFixedThreadPool(4)
    @Volatile
    private var serverRunning = false
    private var boundPort = 8765

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopHttpServer()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                val port = VoiceRepository.getHttpPort(applicationContext)
                startAsForeground(port)
                if (!serverRunning || boundPort != port) {
                    stopHttpServer()
                    startHttpServer(port)
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        stopHttpServer()
        workerPool.shutdownNow()
        super.onDestroy()
    }

    private fun startAsForeground(port: Int) {
        val channelId = "lvdou_http_tts_channel"
        val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                channelId,
                "綠豆離線 HTTP TTS 伺服器",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "維持本機 127.0.0.1:$port 離線語音服務，供閱讀/靜讀天下穩定朗讀"
                setShowBadge(false)
            }
            mgr.createNotificationChannel(ch)
        }

        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, HttpTtsServerService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("綠豆離線 TTS 伺服器運行中")
            .setContentText("本機位址：http://127.0.0.1:$port/tts")
            .setContentIntent(openIntent)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "停止服務", stopIntent)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startHttpServer(port: Int) {
        boundPort = port
        serverRunning = true
        isRunning = true
        currentPort = port

        acceptThread = Thread {
            try {
                NativeTtsEngine.ensureInitialized(applicationContext)

                val socket = ServerSocket(port, 32, InetAddress.getByName("127.0.0.1"))
                serverSocket = socket
                Log.i(TAG, "HTTP TTS 伺服器已啟動：http://127.0.0.1:$port")

                while (serverRunning && !socket.isClosed) {
                    val client = try {
                        socket.accept()
                    } catch (_: Exception) {
                        break
                    }
                    workerPool.execute { handleClient(client) }
                }
            } catch (e: Exception) {
                Log.e(TAG, "HTTP TTS 伺服器異常", e)
            } finally {
                serverRunning = false
                isRunning = false
            }
        }.apply {
            name = "LvdouHttpAccept"
            isDaemon = true
            start()
        }
    }

    private fun stopHttpServer() {
        serverRunning = false
        isRunning = false
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
        acceptThread = null
    }

    private fun readHeaderLine(input: BufferedInputStream): String? {
        val baos = ByteArrayOutputStream(128)
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (baos.size() == 0) null else baos.toString("ISO_8859_1")
            }
            if (b == '\n'.code) break
            if (b != '\r'.code) baos.write(b)
            if (baos.size() > 16384) return null
        }
        return baos.toString("ISO_8859_1")
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.soTimeout = 15000
            val input = BufferedInputStream(socket.getInputStream())
            val output = socket.getOutputStream()

            val requestLine = readHeaderLine(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) {
                writeText(output, 400, "Bad Request", "application/json; charset=utf-8", """{"error":"bad request"}""")
                return
            }

            val method = parts[0].uppercase()
            val fullTarget = parts[1]

            val headers = HashMap<String, String>()
            while (true) {
                val line = readHeaderLine(input) ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) {
                    headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
                }
            }

            if (method == "OPTIONS") {
                writeBytes(output, 204, "No Content", "text/plain", ByteArray(0))
                return
            }

            val qIdx = fullTarget.indexOf('?')
            val path = if (qIdx >= 0) fullTarget.substring(0, qIdx) else fullTarget
            val queryStr = if (qIdx >= 0) fullTarget.substring(qIdx + 1) else ""
            val queryParams = parseQuery(queryStr)

            val contentLength = headers["content-length"]?.toIntOrNull()?.coerceIn(0, 1024 * 1024) ?: 0
            val bodyBytes = if (contentLength > 0) readExact(input, contentLength) else ByteArray(0)

            when (path) {
                "/", "/health" -> {
                    val selId = VoiceRepository.getSelectedVoiceId(applicationContext)
                    val obj = JSONObject().apply {
                        put("status", "ok")
                        put("service", "LvdouTTS-Android")
                        put("engine_ready", NativeTtsEngine.isReady())
                        put("voice_count", VoiceRepository.getAllVoices(applicationContext).size)
                        put("selected_voice", selId)
                        put("rotation_enabled", VoiceRepository.isRotationEnabled(applicationContext))
                        put("rotation_mode", VoiceRepository.getRotationMode(applicationContext))
                        put("rotation_every_n", VoiceRepository.getRotationEveryN(applicationContext))
                        put("rotation_pool", VoiceRepository.getRotationPoolMode(applicationContext))
                        put("model_version", NativeTtsEngine.getModelVersionSummary(applicationContext))
                        put("port", boundPort)
                    }
                    writeText(output, 200, "OK", "application/json; charset=utf-8", obj.toString(2))
                }

                "/voices" -> {
                    val arr = JSONArray()
                    VoiceRepository.getAllVoices(applicationContext).forEach { arr.put(it.toJson()) }
                    val obj = JSONObject().apply {
                        put("total", arr.length())
                        put("voices", arr)
                    }
                    writeText(output, 200, "OK", "application/json; charset=utf-8", obj.toString())
                }

                "/legado_config" -> {
                    val vid = queryParams["voice"] ?: VoiceRepository.getSelectedVoiceId(applicationContext)
                    val json = buildLegadoJson(applicationContext, vid)
                    writeText(output, 200, "OK", "application/json; charset=utf-8", json)
                }

                "/tts" -> handleTtsRequest(output, method, headers["content-type"].orEmpty(), queryParams, bodyBytes)

                else -> writeText(output, 404, "Not Found", "application/json; charset=utf-8", """{"error":"not found"}""")
            }
        } catch (e: Exception) {
            Log.w(TAG, "處理 HTTP 請求異常: ${e.message}")
        } finally {
            try {
                socket.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun handleTtsRequest(
        output: OutputStream,
        method: String,
        contentType: String,
        query: Map<String, String>,
        bodyBytes: ByteArray
    ) {
        val params = HashMap<String, String>(query)
        if (method == "POST" && bodyBytes.isNotEmpty()) {
            val bodyText = bodyBytes.toString(Charsets.UTF_8)
            if (contentType.contains("json", ignoreCase = true) || bodyText.trimStart().startsWith("{")) {
                try {
                    val obj = JSONObject(bodyText)
                    if (obj.has("text")) params["text"] = obj.optString("text")
                    if (obj.has("voice")) params["voice"] = obj.optString("voice")
                    if (obj.has("speaker")) params["speaker"] = obj.optString("speaker")
                    if (obj.has("speed")) params["speed"] = obj.optString("speed")
                    if (obj.has("air")) params["air"] = obj.optString("air")
                    if (obj.has("pause")) params["pause"] = obj.optString("pause")
                    if (obj.has("rotate")) params["rotate"] = obj.optString("rotate")
                } catch (_: Exception) {
                }
            } else {
                params.putAll(parseQuery(bodyText))
            }
        }

        val text = params["text"] ?: params["t"] ?: ""
        if (text.isBlank()) {
            writeText(output, 400, "Bad Request", "application/json; charset=utf-8", """{"error":"missing text parameter"}""")
            return
        }

        val voiceId = params["voice"] ?: params["speaker"] ?: params["v"]
            ?: VoiceRepository.getSelectedVoiceId(applicationContext)
        val narratorVoice = VoiceRepository.findVoice(applicationContext, voiceId)

        val defaultSpeed = VoiceRepository.getGlobalSpeed(applicationContext)
        val rawSpeed = params["speed"]?.toFloatOrNull() ?: params["rate"]?.toFloatOrNull()
        val speedMul = when {
            rawSpeed == null || rawSpeed <= 0f -> defaultSpeed
            rawSpeed > 3.0f -> (rawSpeed / 15.0f).coerceIn(0.6f, 1.8f)
            else -> rawSpeed.coerceIn(0.6f, 1.8f)
        }

        val airScale = params["air"]?.toFloatOrNull()?.coerceIn(0.4f, 1.6f)
            ?: VoiceRepository.getAirScale(applicationContext)
        val pauseMs = params["pause"]?.toIntOrNull()?.coerceIn(0, 800)
            ?: VoiceRepository.getPauseMs(applicationContext)

        val forceRotate: Boolean? = when (params["rotate"]?.lowercase()) {
            "1", "true", "on" -> true
            "0", "false", "off" -> false
            else -> null
        }

        val pcm = NativeTtsEngine.synthesizeLongTextWithRotation(
            context = applicationContext,
            rawText = text,
            narratorVoice = narratorVoice,
            speedMul = speedMul,
            airScale = airScale,
            pauseMs = pauseMs,
            forceRotation = forceRotate
        )
        if (pcm.isEmpty()) {
            val wav = TextProcessor.buildWavBytes(ShortArray(2400), NativeTtsEngine.SAMPLE_RATE)
            writeBytes(output, 200, "OK", "audio/wav", wav)
            return
        }

        val wav = TextProcessor.buildWavBytes(pcm, NativeTtsEngine.SAMPLE_RATE)
        writeBytes(output, 200, "OK", "audio/wav", wav)
    }

    private fun readExact(input: BufferedInputStream, length: Int): ByteArray {
        val buf = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = input.read(buf, read, length - read)
            if (n <= 0) break
            read += n
        }
        return if (read == length) buf else buf.copyOf(read)
    }

    private fun parseQuery(qs: String): Map<String, String> {
        val map = HashMap<String, String>()
        if (qs.isBlank()) return map
        for (pair in qs.split('&')) {
            if (pair.isEmpty()) continue
            val eq = pair.indexOf('=')
            val k = if (eq >= 0) pair.substring(0, eq) else pair
            val v = if (eq >= 0) pair.substring(eq + 1) else ""
            try {
                map[URLDecoder.decode(k, "UTF-8").lowercase()] = URLDecoder.decode(v, "UTF-8")
            } catch (_: Exception) {
                map[k.lowercase()] = v
            }
        }
        return map
    }

    private fun writeText(out: OutputStream, code: Int, reason: String, contentType: String, body: String) {
        writeBytes(out, code, reason, contentType, body.toByteArray(Charsets.UTF_8))
    }

    private fun writeBytes(out: OutputStream, code: Int, reason: String, contentType: String, body: ByteArray) {
        val header = buildString {
            append("HTTP/1.1 ").append(code).append(' ').append(reason).append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Content-Length: ").append(body.size).append("\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n")
            append("Access-Control-Allow-Headers: Content-Type\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(header.toByteArray(Charsets.ISO_8859_1))
        if (body.isNotEmpty()) out.write(body)
        out.flush()
    }

    companion object {
        private const val TAG = "LvdouTTS-HTTP"
        private const val NOTIFICATION_ID = 8765
        const val ACTION_START = "com.lvdoutts.app.ACTION_START_HTTP"
        const val ACTION_STOP = "com.lvdoutts.app.ACTION_STOP_HTTP"

        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        var currentPort: Int = 8765
            private set

        fun start(context: Context) {
            val intent = Intent(context, HttpTtsServerService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, HttpTtsServerService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }

        fun buildLegadoJson(context: Context, voiceId: String): String {
            val port = VoiceRepository.getHttpPort(context)
            val voice = VoiceRepository.findVoice(context, voiceId)
            val speed = VoiceRepository.getGlobalSpeed(context)
            val url = "http://127.0.0.1:$port/tts?text={{java.encodeURI(speakText)}}&voice=${voice.id}&speed=$speed"
            val obj = JSONObject().apply {
                put("contentType", "audio/wav")
                put("id", System.currentTimeMillis())
                put("loginCheckJs", "")
                put("name", "綠豆離線TTS (${voice.shortName})")
                put("url", url)
            }
            return obj.toString(2)
        }
    }
}
