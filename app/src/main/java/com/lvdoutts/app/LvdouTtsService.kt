package com.lvdoutts.app

import android.media.AudioFormat
import android.speech.tts.SynthesisCallback
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService
import android.speech.tts.Voice
import java.util.Locale
import kotlin.math.ln
import kotlin.math.min

class LvdouTtsService : TextToSpeechService() {

    @Volatile
    private var isStopped = false

    @Volatile
    private var activeVoiceName: String? = null

    override fun onCreate() {
        super.onCreate()
        // 背景預先初始化原生引擎與繁簡字典，降低首次朗讀延遲
        Thread {
            NativeTtsEngine.ensureInitialized(applicationContext)
        }.start()
    }

    private fun isChineseLang(lang: String?): Boolean {
        val l = lang?.lowercase(Locale.US) ?: return false
        return l == "zh" || l == "zho" || l == "chi" || l == "cmn"
    }

    override fun onIsLanguageAvailable(lang: String?, country: String?, variant: String?): Int {
        if (!isChineseLang(lang)) return TextToSpeech.LANG_NOT_SUPPORTED
        val c = country?.uppercase(Locale.US).orEmpty()
        return when {
            c.isEmpty() -> TextToSpeech.LANG_AVAILABLE
            c in setOf("TW", "TWN", "CN", "CHN", "HK", "HKG", "SG", "SGP", "MO", "MAC") ->
                TextToSpeech.LANG_COUNTRY_AVAILABLE
            else -> TextToSpeech.LANG_AVAILABLE
        }
    }

    override fun onGetLanguage(): Array<String> = arrayOf("zho", "TWN", "")

    override fun onLoadLanguage(lang: String?, country: String?, variant: String?): Int =
        onIsLanguageAvailable(lang, country, variant)

    override fun onGetVoices(): List<Voice> {
        val all = VoiceRepository.getAllVoices(applicationContext)
        return all.map { v ->
            Voice(
                v.id,
                Locale.TRADITIONAL_CHINESE,
                Voice.QUALITY_HIGH,
                Voice.LATENCY_NORMAL,
                false,
                setOf(v.gender, v.group, "offline")
            )
        }
    }

    override fun onGetDefaultVoiceNameFor(lang: String?, country: String?, variant: String?): String =
        VoiceRepository.getSelectedVoiceId(applicationContext)

    override fun onIsValidVoiceName(voiceName: String?): Int {
        if (voiceName.isNullOrBlank()) return TextToSpeech.ERROR
        val all = VoiceRepository.getAllVoices(applicationContext)
        return if (all.any { it.id.equals(voiceName, ignoreCase = true) }) {
            TextToSpeech.SUCCESS
        } else {
            TextToSpeech.ERROR
        }
    }

    override fun onLoadVoice(voiceName: String?): Int {
        return if (onIsValidVoiceName(voiceName) == TextToSpeech.SUCCESS) {
            activeVoiceName = voiceName
            TextToSpeech.SUCCESS
        } else {
            TextToSpeech.ERROR
        }
    }

    override fun onStop() {
        isStopped = true
    }

    override fun onSynthesizeText(request: SynthesisRequest?, callback: SynthesisCallback?) {
        if (request == null || callback == null) return
        isStopped = false

        val text = request.charSequenceText?.toString().orEmpty()
        if (text.isBlank()) {
            callback.done()
            return
        }

        if (!NativeTtsEngine.ensureInitialized(applicationContext)) {
            callback.error()
            return
        }

        val chunks = TextProcessor.splitIntoChunks(text, maxChars = 42)
        if (chunks.isEmpty()) {
            callback.done()
            return
        }

        // 若閱讀器有明確指定音色則使用它，否則即時跟隨 App 主介面目前選中的預設音色
        val requestedId = request.voiceName?.takeIf { it.isNotBlank() }
            ?: activeVoiceName?.takeIf { it.isNotBlank() }
            ?: VoiceRepository.getSelectedVoiceId(applicationContext)
        val voice = VoiceRepository.findVoice(applicationContext, requestedId)

        val readerRate = if (request.speechRate > 0) request.speechRate / 100.0f else 1.0f
        val speedMul = (readerRate.coerceIn(0.6f, 1.8f) * VoiceRepository.getGlobalSpeed(applicationContext))
            .coerceIn(0.6f, 1.8f)

        val readerPitch = if (request.pitch > 0) request.pitch / 100.0 else 1.0
        val pitchOffsetSemi = (12.0 * ln(readerPitch.coerceIn(0.5, 2.0)) / ln(2.0))
            .toFloat()
            .coerceIn(-8.0f, 8.0f)

        val airScale = VoiceRepository.getAirScale(applicationContext)
        val pauseMs = VoiceRepository.getPauseMs(applicationContext)
        val silenceBytes = if (pauseMs > 0) {
            ByteArray(((NativeTtsEngine.SAMPLE_RATE * pauseMs) / 1000) * 2)
        } else {
            ByteArray(0)
        }

        if (callback.start(NativeTtsEngine.SAMPLE_RATE, AudioFormat.ENCODING_PCM_16BIT, 1) != TextToSpeech.SUCCESS) {
            return
        }

        val maxBuf = callback.maxBufferSize.coerceAtLeast(4096)

        for ((idx, chunk) in chunks.withIndex()) {
            if (isStopped) break

            val pcm = NativeTtsEngine.synthesizeChunk(
                context = applicationContext,
                chunk = chunk,
                voice = voice,
                speedMul = speedMul,
                airScale = airScale,
                pitchOffsetSemi = pitchOffsetSemi,
                seed = idx + 1
            )
            if (isStopped) break

            if (pcm.isNotEmpty()) {
                val bytes = TextProcessor.pcm16ToByteArray(pcm)
                if (!writeBytes(callback, bytes, maxBuf)) break
            }

            if (idx < chunks.lastIndex && silenceBytes.isNotEmpty() && !isStopped) {
                if (!writeBytes(callback, silenceBytes, maxBuf)) break
            }
        }

        if (!isStopped) {
            callback.done()
        }
    }

    private fun writeBytes(callback: SynthesisCallback, data: ByteArray, maxBuf: Int): Boolean {
        var offset = 0
        while (offset < data.size && !isStopped) {
            val count = min(maxBuf, data.size - offset)
            val status = callback.audioAvailable(data, offset, count)
            if (status != TextToSpeech.SUCCESS) {
                return false
            }
            offset += count
        }
        return !isStopped
    }
}