package com.lvdoutts.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech

class CheckVoiceDataActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        when (intent?.action) {
            TextToSpeech.Engine.ACTION_GET_SAMPLE_TEXT -> {
                val data = Intent().apply {
                    putExtra(
                        TextToSpeech.Engine.EXTRA_SAMPLE_TEXT,
                        "各位聽眾大家好，現在為您示範綠豆離線語音朗讀效果，聲音自然清晰。"
                    )
                }
                setResult(RESULT_OK, data)
            }

            TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA -> {
                // 模型已內建於 APK 內，無需另外下載
                setResult(RESULT_OK)
            }

            else -> {
                val available = arrayListOf("zho-TWN", "zho-CHN", "zho-HKG", "zho")
                val unavailable = arrayListOf<String>()
                val data = Intent().apply {
                    putStringArrayListExtra(TextToSpeech.Engine.EXTRA_AVAILABLE_VOICES, available)
                    putStringArrayListExtra(TextToSpeech.Engine.EXTRA_UNAVAILABLE_VOICES, unavailable)
                }
                setResult(TextToSpeech.Engine.CHECK_VOICE_DATA_PASS, data)
            }
        }
        finish()
    }
}