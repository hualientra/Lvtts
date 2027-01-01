package com.lvdoutts.app

import android.content.Context
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class UpdateResult(
    val success: Boolean,
    val updated: Boolean,
    val message: String
)

private data class ModelTarget(
    val filename: String,
    val urls: List<String>,
    val minBytes: Int,
    val magic: ByteArray?,
    val desc: String
)

object ModelUpdater {
    private const val API_COMMIT_URL = "https://api.github.com/repos/di404/lvdou-tts/commits/main"
    private const val RAW_BASE = "https://raw.githubusercontent.com/di404/lvdou-tts/main"
    private const val PAGES_BASE = "https://di404.github.io/lvdou-tts"

    private val TARGETS = listOf(
        ModelTarget(
            filename = "lvdou.lvd",
            urls = listOf(
                "$RAW_BASE/web/models/lvdou.lvd",
                "$RAW_BASE/models/lvdou-89kb.lvd",
                "$PAGES_BASE/models/lvdou.lvd"
            ),
            minBytes = 50000,
            magic = "LVD2".toByteArray(Charsets.US_ASCII),
            desc = "綠豆 89KB 語音模型"
        ),
        ModelTarget(
            filename = "g2p.wasm",
            urls = listOf(
                "$RAW_BASE/web/g2p.wasm",
                "$PAGES_BASE/g2p.wasm"
            ),
            minBytes = 5000,
            magic = byteArrayOf(0x00, 'a'.code.toByte(), 's'.code.toByte(), 'm'.code.toByte()),
            desc = "芝麻漢字轉拼音引擎"
        ),
        ModelTarget(
            filename = "g2p.zg2u",
            urls = listOf(
                "$RAW_BASE/web/models/g2p.zg2u",
                "$PAGES_BASE/models/g2p.zg2u"
            ),
            minBytes = 5000,
            magic = null,
            desc = "芝麻 10KB 多音字詞庫"
        )
    )

    private fun httpGetBytes(urlStr: String, timeoutMs: Int = 25000): ByteArray {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "LvdouTTS-Android/1.0")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }
            conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                }
                return out.toByteArray()
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun validate(data: ByteArray, minBytes: Int, magic: ByteArray?): Boolean {
        if (data.size < minBytes) return false
        if (magic != null) {
            for (i in magic.indices) {
                if (data[i] != magic[i]) return false
            }
        }
        return true
    }

    private fun readLocalVersion(modelsDir: File): JSONObject {
        val f = File(modelsDir, "version.json")
        if (f.isFile) {
            try {
                return JSONObject(f.readText(Charsets.UTF_8))
            } catch (_: Exception) {
            }
        }
        return JSONObject()
    }

    private fun fetchRemoteCommit(): JSONObject? {
        return try {
            val raw = httpGetBytes(API_COMMIT_URL, timeoutMs = 15000)
            val data = JSONObject(raw.toString(Charsets.UTF_8))
            val sha = data.optString("sha", "")
            val commit = data.optJSONObject("commit")
            val date = commit?.optJSONObject("committer")?.optString("date", "").orEmpty()
            val msg = commit?.optString("message", "").orEmpty().lineSequence().firstOrNull().orEmpty()
            JSONObject().apply {
                put("sha", sha)
                put("date", date)
                put("message", msg)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun downloadOne(modelsDir: File, target: ModelTarget): Boolean {
        val dst = File(modelsDir, target.filename)
        val tmp = File(modelsDir, "${target.filename}.tmp")
        for (url in target.urls) {
            for (attempt in 1..3) {
                try {
                    val data = httpGetBytes(url)
                    if (!validate(data, target.minBytes, target.magic)) {
                        break
                    }
                    tmp.writeBytes(data)
                    if (!tmp.renameTo(dst)) {
                        tmp.copyTo(dst, overwrite = true)
                        tmp.delete()
                    }
                    return true
                } catch (_: Exception) {
                    if (attempt < 3) {
                        try {
                            Thread.sleep(1000)
                        } catch (_: InterruptedException) {
                            break
                        }
                    }
                }
            }
        }
        if (tmp.exists()) tmp.delete()
        return false
    }

    /** 檢查並更新官方 GitHub 最新模型（不影響使用者自訂音色與設定） */
    fun checkAndUpdate(
        context: Context,
        force: Boolean = false,
        onProgress: ((String) -> Unit)? = null
    ): UpdateResult {
        val modelsDir = NativeTtsEngine.getModelsDir(context)
        val localVer = readLocalVersion(modelsDir)
        val localSha = localVer.optString("sha", "")

        onProgress?.invoke("正在連線 GitHub 檢查 di404/lvdou-tts 最新版本...")
        val remoteVer = fetchRemoteCommit()
        val remoteSha = remoteVer?.optString("sha", "").orEmpty()

        val allExist = TARGETS.all { t ->
            val f = File(modelsDir, t.filename)
            f.isFile && f.length() >= t.minBytes
        }

        if (!force && allExist && remoteSha.isNotEmpty() && remoteSha == localSha) {
            return UpdateResult(
                success = true,
                updated = false,
                message = "目前已是最新版本！（Commit: ${remoteSha.take(7)}）"
            )
        }

        for (target in TARGETS) {
            onProgress?.invoke("正在下載：${target.desc}...")
            val ok = downloadOne(modelsDir, target)
            if (!ok) {
                return UpdateResult(
                    success = false,
                    updated = false,
                    message = "下載 ${target.filename} 失敗，請確認網路連線後重試（原本的模型未被覆蓋）。"
                )
            }
        }

        val nowStr = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val newMeta = JSONObject().apply {
            put("repo", "di404/lvdou-tts")
            put("sha", remoteSha.ifEmpty { localSha.ifEmpty { "unknown" } })
            put("date", remoteVer?.optString("date", localVer.optString("date", "")).orEmpty())
            put("message", remoteVer?.optString("message", localVer.optString("message", "")).orEmpty())
            put("updated_at", nowStr)
        }
        File(modelsDir, "version.json").writeText(newMeta.toString(2), Charsets.UTF_8)

        onProgress?.invoke("正在重新載入原生 TTS 引擎...")
        val reloaded = NativeTtsEngine.reload(context)
        return if (reloaded) {
            val tag = newMeta.optString("sha", "").take(7).ifEmpty { "最新" }
            UpdateResult(
                success = true,
                updated = true,
                message = "已成功更新至官方最新模型！（版本: $tag）"
            )
        } else {
            UpdateResult(
                success = false,
                updated = false,
                message = "新版模型載入失敗，已自動還原 APK 內建安全版本。"
            )
        }
    }
}