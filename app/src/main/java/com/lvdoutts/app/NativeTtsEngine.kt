package com.lvdoutts.app

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

object NativeTtsEngine {
    const val SAMPLE_RATE = 24000
    private const val TAG = "LvdouTTS-Engine"

    private val MODEL_FILES = listOf("lvdou.lvd", "g2p.wasm", "g2p.zg2u", "version.json")

    private val lock = Any()
    @Volatile
    private var initialized = false

    init {
        System.loadLibrary("lvdou_tts")
    }

    private external fun nativeInit(
        lvdPath: String,
        g2pWasmPath: String,
        g2pModelPath: String
    ): Boolean

    private external fun nativeRelease()

    private external fun nativeTextToPinyin(text: String): String

    private external fun nativeSynthesizePinyin(
        pinyin: String,
        pitch: Float,
        tract: Float,
        range: Float,
        speed: Float,
        cord: Float,
        air: Float,
        eqMode: String,
        seed: Int
    ): ShortArray

    private external fun nativeSynthesizeText(
        text: String,
        pitch: Float,
        tract: Float,
        range: Float,
        speed: Float,
        cord: Float,
        air: Float,
        eqMode: String,
        seed: Int
    ): ShortArray

    fun getModelsDir(context: Context): File {
        val dir = File(context.applicationContext.filesDir, "models")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun copyBundledAssetsIfNeeded(context: Context, forceCopy: Boolean = false) {
        val modelsDir = getModelsDir(context)
        val assets = context.applicationContext.assets
        for (name in MODEL_FILES) {
            val dst = File(modelsDir, name)
            if (!forceCopy && dst.isFile && dst.length() > 0L) continue
            try {
                assets.open("models/$name").use { input ->
                    val tmp = File(modelsDir, "$name.tmp")
                    FileOutputStream(tmp).use { output ->
                        input.copyTo(output)
                    }
                    if (!tmp.renameTo(dst)) {
                        tmp.copyTo(dst, overwrite = true)
                        tmp.delete()
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "複製內建資產失敗: $name", e)
            }
        }
    }

    fun ensureInitialized(context: Context): Boolean {
        if (initialized) return true
        return synchronized(lock) {
            if (initialized) return@synchronized true
            copyBundledAssetsIfNeeded(context, forceCopy = false)
            val dir = getModelsDir(context)
            val lvd = File(dir, "lvdou.lvd")
            val wasm = File(dir, "g2p.wasm")
            val g2p = File(dir, "g2p.zg2u")

            if (!lvd.isFile || !wasm.isFile || !g2p.isFile) {
                copyBundledAssetsIfNeeded(context, forceCopy = true)
            }

            val ok = nativeInit(lvd.absolutePath, wasm.absolutePath, g2p.absolutePath)
            if (!ok) {
                Log.w(TAG, "載入模型失敗，嘗試還原內建備份...")
                copyBundledAssetsIfNeeded(context, forceCopy = true)
                initialized = nativeInit(lvd.absolutePath, wasm.absolutePath, g2p.absolutePath)
            } else {
                initialized = true
            }
            initialized
        }
    }

    fun reload(context: Context): Boolean = synchronized(lock) {
        initialized = false
        nativeRelease()
        ensureInitialized(context)
    }

    fun isReady(): Boolean = initialized

    fun getModelVersionSummary(context: Context): String {
        val verFile = File(getModelsDir(context), "version.json")
        if (verFile.isFile) {
            try {
                val obj = JSONObject(verFile.readText(Charsets.UTF_8))
                val sha = obj.optString("sha", "").take(7)
                val dt = obj.optString("updated_at", obj.optString("bundled_at", ""))
                return "綠豆 89KB + 芝麻 10KB (版本 ${sha.ifEmpty { "已就緒" }} | $dt)"
            } catch (_: Exception) {
            }
        }
        return if (initialized) "綠豆 89KB + 芝麻 10KB (已就緒)" else "等待初始化..."
    }

    /** 單句合成，返回 24kHz 16-bit PCM */
    fun synthesizeChunk(
        context: Context,
        chunk: String,
        voice: VoicePreset,
        speedMul: Float = 1.0f,
        airScale: Float = 1.0f,
        pitchOffsetSemi: Float = 0.0f,
        seed: Int = 1
    ): ShortArray {
        if (!ensureInitialized(context)) return ShortArray(0)
        val processed = if (VoiceRepository.isAutoT2sEnabled(context)) {
            TextProcessor.toSimplified(context, chunk)
        } else {
            chunk
        }
        if (processed.isBlank()) return ShortArray(0)

        val finalSpeed = (voice.speed * speedMul).coerceIn(0.60f, 1.75f)
        val finalAir = (voice.air * airScale).coerceIn(0.15f, 2.30f)
        val finalPitch = (voice.pitch + pitchOffsetSemi).coerceIn(-16.0f, 10.0f)

        return synchronized(lock) {
            if (!initialized) ShortArray(0)
            else nativeSynthesizeText(
                text = processed,
                pitch = finalPitch,
                tract = voice.tract,
                range = voice.range,
                speed = finalSpeed,
                cord = voice.cord,
                air = finalAir,
                eqMode = voice.eq,
                seed = seed
            )
        }
    }

    /** 固定單一音色長文合成（供音色試聽與自訂工作台使用） */
    fun synthesizeLongText(
        context: Context,
        rawText: String,
        voice: VoicePreset,
        speedMul: Float = 1.0f,
        airScale: Float = 1.0f,
        pauseMs: Int = 180,
        pitchOffsetSemi: Float = 0.0f
    ): ShortArray {
        val chunks = TextProcessor.splitIntoChunks(rawText, maxChars = 45)
        if (chunks.isEmpty()) return ShortArray(0)

        val segments = ArrayList<ShortArray>(chunks.size)
        var totalSamples = 0
        val pauseSamples = ((SAMPLE_RATE * pauseMs.coerceIn(0, 800)) / 1000)

        chunks.forEachIndexed { idx, chunk ->
            val pcm = synthesizeChunk(
                context = context,
                chunk = chunk,
                voice = voice,
                speedMul = speedMul,
                airScale = airScale,
                pitchOffsetSemi = pitchOffsetSemi,
                seed = idx + 1
            )
            if (pcm.isNotEmpty()) {
                segments.add(pcm)
                totalSamples += pcm.size
                if (idx < chunks.lastIndex && pauseSamples > 0) {
                    totalSamples += pauseSamples
                }
            }
        }
        return concatWithPause(segments, totalSamples, pauseSamples)
    }

    /** 支援「每 N 句輪播」與「旁白＋引號對話自動換角」的長文合成 */
    fun synthesizeLongTextWithRotation(
        context: Context,
        rawText: String,
        narratorVoice: VoicePreset,
        speedMul: Float = 1.0f,
        airScale: Float = 1.0f,
        pauseMs: Int = 180,
        pitchOffsetSemi: Float = 0.0f,
        forceRotation: Boolean? = null
    ): ShortArray {
        val rotateEnabled = forceRotation ?: VoiceRepository.isRotationEnabled(context)
        if (!rotateEnabled) {
            return synthesizeLongText(context, rawText, narratorVoice, speedMul, airScale, pauseMs, pitchOffsetSemi)
        }

        val mode = VoiceRepository.getRotationMode(context)
        val isDialogueMode = (mode == VoiceRepository.ROTATE_MODE_DIALOGUE)
        val taggedChunks = TextProcessor.splitIntoTaggedChunks(rawText, maxChars = 45, tagDialogue = isDialogueMode)
        if (taggedChunks.isEmpty()) return ShortArray(0)

        val segments = ArrayList<ShortArray>(taggedChunks.size)
        var totalSamples = 0
        val pauseSamples = ((SAMPLE_RATE * pauseMs.coerceIn(0, 800)) / 1000)
        var prevWasDialogue = false

        taggedChunks.forEachIndexed { idx, (chunk, isDialogue) ->
            val voiceForChunk = if (isDialogueMode) {
                if (!isDialogue) {
                    narratorVoice
                } else {
                    if (!prevWasDialogue) {
                        VoiceRepository.nextVoiceForDialogue(context, narratorVoice)
                    } else {
                        VoiceRepository.getCurrentLastDialogueOrFallback(context, narratorVoice)
                    }
                }
            } else {
                VoiceRepository.nextVoiceForEveryN(context)
            }
            prevWasDialogue = isDialogue

            val pcm = synthesizeChunk(
                context = context,
                chunk = chunk,
                voice = voiceForChunk,
                speedMul = speedMul,
                airScale = airScale,
                pitchOffsetSemi = pitchOffsetSemi,
                seed = idx + 1
            )
            if (pcm.isNotEmpty()) {
                segments.add(pcm)
                totalSamples += pcm.size
                if (idx < taggedChunks.lastIndex && pauseSamples > 0) {
                    totalSamples += pauseSamples
                }
            }
        }
        return concatWithPause(segments, totalSamples, pauseSamples)
    }

    private fun concatWithPause(
        segments: List<ShortArray>,
        totalSamples: Int,
        pauseSamples: Int
    ): ShortArray {
        if (totalSamples <= 0 || segments.isEmpty()) return ShortArray(0)
        val out = ShortArray(totalSamples)
        var pos = 0
        segments.forEachIndexed { idx, seg ->
            System.arraycopy(seg, 0, out, pos, seg.size)
            pos += seg.size
            if (idx < segments.lastIndex && pauseSamples > 0) {
                pos += pauseSamples
            }
        }
        return out
    }
}
