package com.lvdoutts.app

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private val bgExecutor = Executors.newSingleThreadExecutor()
    private val eqKeys = VoiceRepository.EQ_LABELS.keys.toList()
    private val eqDisplayNames = VoiceRepository.EQ_LABELS.values.toList()

    private var activeTrack: AudioTrack? = null
    private var currentGroupVoices: List<VoicePreset> = emptyList()
    private var groupFilterList: List<String> = emptyList()

    // 狀態與設定元件
    private lateinit var tvStatusSummary: TextView
    private lateinit var tvModelStatus: TextView
    private lateinit var tvHttpStatus: TextView
    private lateinit var etHttpPort: EditText
    private lateinit var btnToggleHttp: Button
    private lateinit var btnCopyLegado: Button
    private lateinit var btnOpenTtsSettings: Button
    private lateinit var btnUpdateModel: Button

    // 預設音色與試聽
    private lateinit var spGroupFilter: Spinner
    private lateinit var spVoiceSelect: Spinner
    private lateinit var tvVoiceDesc: TextView
    private lateinit var tvGlobalSpeed: TextView
    private lateinit var sbGlobalSpeed: SeekBar
    private lateinit var tvGlobalAir: TextView
    private lateinit var sbGlobalAir: SeekBar
    private lateinit var tvPauseMs: TextView
    private lateinit var sbPauseMs: SeekBar
    private lateinit var cbAutoT2s: CheckBox
    private lateinit var etPreviewText: EditText
    private lateinit var btnPreviewSelected: Button
    private lateinit var btnSetDefault: Button

    // 多主播自動輪播與小說對話換角
    private lateinit var cbRotationEnabled: CheckBox
    private lateinit var spRotationMode: Spinner
    private lateinit var spRotationPool: Spinner
    private lateinit var layoutEveryNBox: LinearLayout
    private lateinit var tvRotationEveryN: TextView
    private lateinit var sbRotationEveryN: SeekBar
    private lateinit var tvRotationStatus: TextView
    private lateinit var btnPreviewRotation: Button
    private lateinit var btnResetRotation: Button

    // 自訂音色工作台
    private lateinit var btnBaseFemale: Button
    private lateinit var btnBaseMale: Button
    private lateinit var etCustomName: EditText
    private lateinit var spCustomGender: Spinner
    private lateinit var spCustomEq: Spinner
    private lateinit var tvPitchVal: TextView
    private lateinit var sbPitch: SeekBar
    private lateinit var tvTractVal: TextView
    private lateinit var sbTract: SeekBar
    private lateinit var tvRangeVal: TextView
    private lateinit var sbRange: SeekBar
    private lateinit var tvSpeedVal: TextView
    private lateinit var sbSpeed: SeekBar
    private lateinit var tvCordVal: TextView
    private lateinit var sbCord: SeekBar
    private lateinit var tvAirVal: TextView
    private lateinit var sbAir: SeekBar
    private lateinit var btnPreviewCustom: Button
    private lateinit var btnSaveCustom: Button

    // 批量擴充與管理
    private lateinit var etExpandCount: EditText
    private lateinit var spExpandGender: Spinner
    private lateinit var etExpandPrefix: EditText
    private lateinit var btnBatchExpand: Button
    private lateinit var btnManageCustom: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        bindViews()
        setupGlobalSliders()
        setupRotationCard()
        setupCustomStudio()
        setupListeners()
        refreshVoiceSpinners(keepSelectedId = VoiceRepository.getSelectedVoiceId(this))
        updateHttpUi()
        updateRotationUi()
        initEngineInBackground()
    }

    override fun onResume() {
        super.onResume()
        updateHttpUi()
        updateRotationUi()
        updateStatusSummary()
    }

    override fun onDestroy() {
        stopPlayback()
        bgExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun bindViews() {
        tvStatusSummary = findViewById(R.id.tvStatusSummary)
        tvModelStatus = findViewById(R.id.tvModelStatus)
        tvHttpStatus = findViewById(R.id.tvHttpStatus)
        etHttpPort = findViewById(R.id.etHttpPort)
        btnToggleHttp = findViewById(R.id.btnToggleHttp)
        btnCopyLegado = findViewById(R.id.btnCopyLegado)
        btnOpenTtsSettings = findViewById(R.id.btnOpenTtsSettings)
        btnUpdateModel = findViewById(R.id.btnUpdateModel)

        spGroupFilter = findViewById(R.id.spGroupFilter)
        spVoiceSelect = findViewById(R.id.spVoiceSelect)
        tvVoiceDesc = findViewById(R.id.tvVoiceDesc)
        tvGlobalSpeed = findViewById(R.id.tvGlobalSpeed)
        sbGlobalSpeed = findViewById(R.id.sbGlobalSpeed)
        tvGlobalAir = findViewById(R.id.tvGlobalAir)
        sbGlobalAir = findViewById(R.id.sbGlobalAir)
        tvPauseMs = findViewById(R.id.tvPauseMs)
        sbPauseMs = findViewById(R.id.sbPauseMs)
        cbAutoT2s = findViewById(R.id.cbAutoT2s)
        etPreviewText = findViewById(R.id.etPreviewText)
        btnPreviewSelected = findViewById(R.id.btnPreviewSelected)
        btnSetDefault = findViewById(R.id.btnSetDefault)

        cbRotationEnabled = findViewById(R.id.cbRotationEnabled)
        spRotationMode = findViewById(R.id.spRotationMode)
        spRotationPool = findViewById(R.id.spRotationPool)
        layoutEveryNBox = findViewById(R.id.layoutEveryNBox)
        tvRotationEveryN = findViewById(R.id.tvRotationEveryN)
        sbRotationEveryN = findViewById(R.id.sbRotationEveryN)
        tvRotationStatus = findViewById(R.id.tvRotationStatus)
        btnPreviewRotation = findViewById(R.id.btnPreviewRotation)
        btnResetRotation = findViewById(R.id.btnResetRotation)

        btnBaseFemale = findViewById(R.id.btnBaseFemale)
        btnBaseMale = findViewById(R.id.btnBaseMale)
        etCustomName = findViewById(R.id.etCustomName)
        spCustomGender = findViewById(R.id.spCustomGender)
        spCustomEq = findViewById(R.id.spCustomEq)
        tvPitchVal = findViewById(R.id.tvPitchVal)
        sbPitch = findViewById(R.id.sbPitch)
        tvTractVal = findViewById(R.id.tvTractVal)
        sbTract = findViewById(R.id.sbTract)
        tvRangeVal = findViewById(R.id.tvRangeVal)
        sbRange = findViewById(R.id.sbRange)
        tvSpeedVal = findViewById(R.id.tvSpeedVal)
        sbSpeed = findViewById(R.id.sbSpeed)
        tvCordVal = findViewById(R.id.tvCordVal)
        sbCord = findViewById(R.id.sbCord)
        tvAirVal = findViewById(R.id.tvAirVal)
        sbAir = findViewById(R.id.sbAir)
        btnPreviewCustom = findViewById(R.id.btnPreviewCustom)
        btnSaveCustom = findViewById(R.id.btnSaveCustom)

        etExpandCount = findViewById(R.id.etExpandCount)
        spExpandGender = findViewById(R.id.spExpandGender)
        etExpandPrefix = findViewById(R.id.etExpandPrefix)
        btnBatchExpand = findViewById(R.id.btnBatchExpand)
        btnManageCustom = findViewById(R.id.btnManageCustom)

        etHttpPort.setText(VoiceRepository.getHttpPort(this).toString())
        cbAutoT2s.isChecked = VoiceRepository.isAutoT2sEnabled(this)
    }

    private fun initEngineInBackground() {
        tvModelStatus.text = "⏳ 正在初始化綠豆原生核心與離線繁簡字典..."
        bgExecutor.execute {
            val ok = NativeTtsEngine.ensureInitialized(applicationContext)
            runOnUiThread {
                tvModelStatus.text = if (ok) {
                    "✅ 模型就緒：${NativeTtsEngine.getModelVersionSummary(applicationContext)}"
                } else {
                    "❌ 原生引擎初始化失敗，請嘗試點擊「更新模型」"
                }
                updateStatusSummary()
            }
        }
    }

    private fun updateStatusSummary() {
        val all = VoiceRepository.getAllVoices(this)
        val builtin = VoiceRepository.getBuiltinVoices().size
        val custom = VoiceRepository.getCustomVoices(this).size
        val sel = VoiceRepository.findVoice(this, VoiceRepository.getSelectedVoiceId(this))
        val modeTag = if (VoiceRepository.isRotationEnabled(this)) {
            if (VoiceRepository.getRotationMode(this) == VoiceRepository.ROTATE_MODE_DIALOGUE) {
                "🎭 旁白(${sel.id})＋對話換角"
            } else {
                "🎲 每 ${VoiceRepository.getRotationEveryN(this)} 句輪播換主播"
            }
        } else {
            "單主播：${sel.shortName}"
        }
        tvStatusSummary.text = "總計 ${all.size} 位正常男女音色（內建 $builtin + 自訂 $custom）\n目前模式：$modeTag"
        btnManageCustom.text = "📋 管理 / 刪除自訂音色 ($custom 位)"
    }

    private fun updateHttpUi() {
        if (HttpTtsServerService.isRunning) {
            val p = HttpTtsServerService.currentPort
            tvHttpStatus.text = "🟢 運行中：http://127.0.0.1:$p/tts"
            btnToggleHttp.text = "停止 HTTP 伺服器"
        } else {
            val p = VoiceRepository.getHttpPort(this)
            tvHttpStatus.text = "⚪ 未啟動（預設連接埠 $p）"
            btnToggleHttp.text = "啟動 HTTP 伺服器"
        }
    }

    private fun setupGlobalSliders() {
        val initSpeed = VoiceRepository.getGlobalSpeed(this)
        sbGlobalSpeed.max = 90
        sbGlobalSpeed.progress = ((initSpeed - 0.60f) * 100f).roundToInt().coerceIn(0, 90)
        tvGlobalSpeed.text = String.format(Locale.US, "全域語速倍率：%.2fx", initSpeed)
        sbGlobalSpeed.setOnSeekBarChangeListener(simpleSeekListener { p ->
            val v = 0.60f + p * 0.01f
            tvGlobalSpeed.text = String.format(Locale.US, "全域語速倍率：%.2fx", v)
            VoiceRepository.setGlobalSpeed(this, v)
        })

        val initAir = VoiceRepository.getAirScale(this)
        sbGlobalAir.max = 100
        sbGlobalAir.progress = ((initAir - 0.50f) * 100f).roundToInt().coerceIn(0, 100)
        tvGlobalAir.text = String.format(Locale.US, "氣流呼吸質感：%.2fx", initAir)
        sbGlobalAir.setOnSeekBarChangeListener(simpleSeekListener { p ->
            val v = 0.50f + p * 0.01f
            tvGlobalAir.text = String.format(Locale.US, "氣流呼吸質感：%.2fx", v)
            VoiceRepository.setAirScale(this, v)
        })

        val initPause = VoiceRepository.getPauseMs(this)
        sbPauseMs.max = 50
        sbPauseMs.progress = (initPause / 10).coerceIn(0, 50)
        tvPauseMs.text = "句間停頓留白：$initPause 毫秒"
        sbPauseMs.setOnSeekBarChangeListener(simpleSeekListener { p ->
            val ms = p * 10
            tvPauseMs.text = "句間停頓留白：$ms 毫秒"
            VoiceRepository.setPauseMs(this, ms)
        })

        cbAutoT2s.setOnCheckedChangeListener { _, isChecked ->
            VoiceRepository.setAutoT2sEnabled(this, isChecked)
        }
    }

    private fun setupRotationCard() {
        spRotationMode.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            listOf(
                "小說模式：旁白固定＋引號「」/“”對話自動換角",
                "均勻輪播：每隔 N 句自動跨組隨機換主播"
            )
        )
        spRotationPool.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            listOf(
                "全部正常男女音色混合（240+ 位）",
                "僅抽樣正常女聲",
                "僅抽樣正常男聲",
                "僅抽樣手動新增 / 擴充的自訂音色"
            )
        )

        cbRotationEnabled.isChecked = VoiceRepository.isRotationEnabled(this)
        spRotationMode.setSelection(
            if (VoiceRepository.getRotationMode(this) == VoiceRepository.ROTATE_MODE_EVERY_N) 1 else 0
        )
        spRotationPool.setSelection(
            when (VoiceRepository.getRotationPoolMode(this)) {
                VoiceRepository.POOL_FEMALE -> 1
                VoiceRepository.POOL_MALE -> 2
                VoiceRepository.POOL_CUSTOM_ONLY -> 3
                else -> 0
            }
        )

        sbRotationEveryN.max = 49 // 1 ~ 50 句
        val initEveryN = VoiceRepository.getRotationEveryN(this)
        sbRotationEveryN.progress = (initEveryN - 1).coerceIn(0, 49)
        tvRotationEveryN.text = "每隔幾句自動換主播：$initEveryN 句"

        cbRotationEnabled.setOnCheckedChangeListener { _, checked ->
            VoiceRepository.setRotationEnabled(this, checked)
            updateRotationUi()
            updateStatusSummary()
        }

        spRotationMode.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                val mode = if (pos == 1) VoiceRepository.ROTATE_MODE_EVERY_N else VoiceRepository.ROTATE_MODE_DIALOGUE
                if (VoiceRepository.getRotationMode(this@MainActivity) != mode) {
                    VoiceRepository.setRotationMode(this@MainActivity, mode)
                }
                updateRotationUi()
                updateStatusSummary()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        spRotationPool.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                val pool = when (pos) {
                    1 -> VoiceRepository.POOL_FEMALE
                    2 -> VoiceRepository.POOL_MALE
                    3 -> VoiceRepository.POOL_CUSTOM_ONLY
                    else -> VoiceRepository.POOL_ALL
                }
                if (VoiceRepository.getRotationPoolMode(this@MainActivity) != pool) {
                    VoiceRepository.setRotationPoolMode(this@MainActivity, pool)
                }
                updateRotationUi()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        sbRotationEveryN.setOnSeekBarChangeListener(simpleSeekListener { p ->
            val n = p + 1
            tvRotationEveryN.text = "每隔幾句自動換主播：$n 句"
            VoiceRepository.setRotationEveryN(this, n)
            updateRotationUi()
            updateStatusSummary()
        })

        btnResetRotation.setOnClickListener {
            VoiceRepository.resetRotation()
            toast("已重置多主播輪播順序與計數器！")
        }

        btnPreviewRotation.setOnClickListener {
            previewRotationSample()
        }
    }

    private fun updateRotationUi() {
        val enabled = VoiceRepository.isRotationEnabled(this)
        val isEveryN = (VoiceRepository.getRotationMode(this) == VoiceRepository.ROTATE_MODE_EVERY_N)
        layoutEveryNBox.visibility = if (isEveryN) View.VISIBLE else View.GONE

        val poolCount = VoiceRepository.getRotationPool(this).size
        val narrator = VoiceRepository.findVoice(this, VoiceRepository.getSelectedVoiceId(this))
        tvRotationStatus.text = if (!enabled) {
            "目前狀態：未啟用（固定使用「${narrator.shortName}」朗讀）"
        } else if (isEveryN) {
            "目前狀態：🟢 啟用中｜每 ${VoiceRepository.getRotationEveryN(this)} 句隨機換人（音色池 $poolCount 位）"
        } else {
            "目前狀態：🟢 啟用中｜旁白固定「${narrator.shortName}」，引號對話從 $poolCount 位角色中自動換角"
        }
    }

    private fun previewRotationSample() {
        val sampleText = if (VoiceRepository.getRotationMode(this) == VoiceRepository.ROTATE_MODE_DIALOGUE) {
            "夜深了，巷口傳來輕輕的腳步聲。「請問，這裡是青雲書屋嗎？」少年輕聲問道。老人抬起頭微笑著說：「歡迎進來坐坐，外頭風挺大的。」"
        } else {
            "第一章的開頭總是充滿驚喜。微風輕輕吹過窗邊的竹林。遠方的鐘聲慢慢響起。我們繼續聽下一段精彩的故事。"
        }
        val narrator = VoiceRepository.findVoice(this, VoiceRepository.getSelectedVoiceId(this))
        val oldLabel = btnPreviewRotation.text
        btnPreviewRotation.isEnabled = false
        btnPreviewRotation.text = "⏳ 合成試聽中..."

        bgExecutor.execute {
            val pcm = NativeTtsEngine.synthesizeLongTextWithRotation(
                context = applicationContext,
                rawText = sampleText,
                narratorVoice = narrator,
                speedMul = VoiceRepository.getGlobalSpeed(applicationContext),
                airScale = VoiceRepository.getAirScale(applicationContext),
                pauseMs = VoiceRepository.getPauseMs(applicationContext),
                forceRotation = true
            )
            runOnUiThread {
                btnPreviewRotation.isEnabled = true
                btnPreviewRotation.text = oldLabel
                if (pcm.isEmpty()) {
                    toast("輪播試聽失敗，請確認模型已載入")
                } else {
                    playPcm(pcm)
                }
            }
        }
    }

    private fun setupCustomStudio() {
        spCustomGender.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            listOf("女聲 (Female)", "男聲 (Male)")
        )
        spCustomEq.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            eqDisplayNames
        )
        spExpandGender.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            listOf("男女各半混合", "全部生成正常女聲", "全部生成正常男聲")
        )

        sbPitch.max = 32
        sbTract.max = 37
        sbRange.max = 9
        sbSpeed.max = 20
        sbCord.max = 26
        sbAir.max = 31

        sbPitch.setOnSeekBarChangeListener(simpleSeekListener {
            tvPitchVal.text = String.format(Locale.US, "音高 (Pitch)：%+.1f 半音", currentCustomPitch())
        })
        sbTract.setOnSeekBarChangeListener(simpleSeekListener {
            tvTractVal.text = String.format(Locale.US, "嗓門粗細 (Tract)：%.2f", currentCustomTract())
        })
        sbRange.setOnSeekBarChangeListener(simpleSeekListener {
            tvRangeVal.text = String.format(Locale.US, "語調起伏 (Range)：%.2f", currentCustomRange())
        })
        sbSpeed.setOnSeekBarChangeListener(simpleSeekListener {
            tvSpeedVal.text = String.format(Locale.US, "預設語速 (Speed)：%.2f", currentCustomSpeed())
        })
        sbCord.setOnSeekBarChangeListener(simpleSeekListener {
            tvCordVal.text = String.format(Locale.US, "聲帶飽滿 (Cord)：%.2f", currentCustomCord())
        })
        sbAir.setOnSeekBarChangeListener(simpleSeekListener {
            tvAirVal.text = String.format(Locale.US, "氣流呼吸感 (Air)：%.2f", currentCustomAir())
        })

        applyBasePreset("female")
    }

    private fun currentCustomPitch(): Float = -12.0f + sbPitch.progress * 0.5f
    private fun currentCustomTract(): Float = 0.78f + sbTract.progress * 0.01f
    private fun currentCustomRange(): Float = 0.85f + sbRange.progress * 0.05f
    private fun currentCustomSpeed(): Float = 0.82f + sbSpeed.progress * 0.02f
    private fun currentCustomCord(): Float = 0.72f + sbCord.progress * 0.02f
    private fun currentCustomAir(): Float = 0.25f + sbAir.progress * 0.05f

    private fun applyBasePreset(gender: String) {
        if (gender == "female") {
            spCustomGender.setSelection(0)
            sbPitch.progress = ((0.5f + 12.0f) / 0.5f).roundToInt()
            sbTract.progress = ((1.02f - 0.78f) / 0.01f).roundToInt()
            sbRange.progress = ((1.05f - 0.85f) / 0.05f).roundToInt()
            sbSpeed.progress = ((1.00f - 0.82f) / 0.02f).roundToInt()
            sbCord.progress = ((0.96f - 0.72f) / 0.02f).roundToInt()
            sbAir.progress = ((0.95f - 0.25f) / 0.05f).roundToInt()
            spCustomEq.setSelection(eqKeys.indexOf("neutral").coerceAtLeast(0))
        } else {
            spCustomGender.setSelection(1)
            sbPitch.progress = ((-8.5f + 12.0f) / 0.5f).roundToInt()
            sbTract.progress = ((0.85f - 0.78f) / 0.01f).roundToInt()
            sbRange.progress = ((1.05f - 0.85f) / 0.05f).roundToInt()
            sbSpeed.progress = ((0.96f - 0.82f) / 0.02f).roundToInt()
            sbCord.progress = ((0.98f - 0.72f) / 0.02f).roundToInt()
            sbAir.progress = ((0.90f - 0.25f) / 0.05f).roundToInt()
            spCustomEq.setSelection(eqKeys.indexOf("warm").coerceAtLeast(0))
        }
    }

    private fun setupListeners() {
        btnOpenTtsSettings.setOnClickListener {
            try {
                startActivity(Intent("com.android.settings.TTS_SETTINGS"))
            } catch (_: Exception) {
                toast("請手動前往：手機設定 → 系統 → 語言與輸入法 → 文字轉語音輸出")
            }
        }

        btnToggleHttp.setOnClickListener {
            if (HttpTtsServerService.isRunning) {
                HttpTtsServerService.stop(this)
                btnToggleHttp.postDelayed({ updateHttpUi() }, 350)
            } else {
                val port = etHttpPort.text.toString().trim().toIntOrNull()
                if (port == null || port !in 1024..65535) {
                    toast("連接埠請輸入 1024 ~ 65535 之間的數字")
                    return@setOnClickListener
                }
                VoiceRepository.setHttpPort(this, port)
                requestNotificationIfNeeded()
                HttpTtsServerService.start(this)
                btnToggleHttp.postDelayed({ updateHttpUi() }, 450)
                toast("已啟動本機離線 HTTP TTS 伺服器 (連接埠 $port)")
            }
        }

        btnCopyLegado.setOnClickListener {
            val selId = getSelectedSpinnerVoice()?.id ?: VoiceRepository.getSelectedVoiceId(this)
            val json = HttpTtsServerService.buildLegadoJson(this, selId)
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("Legado TTS JSON", json))
            toast("已複製閱讀 (Legado) 匯入設定 JSON！直接到閱讀 → 朗讀引擎 → 匯入剪貼簿")
        }

        btnUpdateModel.setOnClickListener {
            btnUpdateModel.isEnabled = false
            btnUpdateModel.text = "⏳ 檢查更新中..."
            bgExecutor.execute {
                val res = ModelUpdater.checkAndUpdate(
                    context = applicationContext,
                    force = false,
                    onProgress = { msg -> runOnUiThread { tvModelStatus.text = "⏳ $msg" } }
                )
                runOnUiThread {
                    btnUpdateModel.isEnabled = true
                    btnUpdateModel.text = "🔄 檢查並更新官方模型"
                    tvModelStatus.text = if (res.success) {
                        "✅ ${res.message}\n${NativeTtsEngine.getModelVersionSummary(applicationContext)}"
                    } else {
                        "⚠️ ${res.message}"
                    }
                    toast(res.message)
                }
            }
        }

        btnPreviewSelected.setOnClickListener {
            val voice = getSelectedSpinnerVoice() ?: return@setOnClickListener
            previewVoice(
                voice = voice,
                speedMul = VoiceRepository.getGlobalSpeed(this),
                airScale = VoiceRepository.getAirScale(this),
                triggerBtn = btnPreviewSelected
            )
        }

        btnSetDefault.setOnClickListener {
            val voice = getSelectedSpinnerVoice() ?: return@setOnClickListener
            VoiceRepository.setSelectedVoiceId(this, voice.id)
            updateRotationUi()
            updateStatusSummary()
            toast("已將「${voice.shortName}」設為預設音色 / 小說旁白！")
        }

        btnBaseFemale.setOnClickListener { applyBasePreset("female") }
        btnBaseMale.setOnClickListener { applyBasePreset("male") }

        btnPreviewCustom.setOnClickListener {
            val tempVoice = buildTempCustomVoice()
            previewVoice(tempVoice, speedMul = 1.0f, airScale = 1.0f, triggerBtn = btnPreviewCustom)
        }

        btnSaveCustom.setOnClickListener {
            val gender = if (spCustomGender.selectedItemPosition == 1) "male" else "female"
            val eq = eqKeys.getOrElse(spCustomEq.selectedItemPosition) { "neutral" }
            val created = VoiceRepository.addCustomVoice(
                context = this,
                rawName = etCustomName.text.toString(),
                gender = gender,
                pitch = currentCustomPitch(),
                tract = currentCustomTract(),
                range = currentCustomRange(),
                speed = currentCustomSpeed(),
                cord = currentCustomCord(),
                air = currentCustomAir(),
                eq = eq
            )
            etCustomName.setText("")
            VoiceRepository.setSelectedVoiceId(this, created.id)
            refreshVoiceSpinners(keepSelectedId = created.id)
            updateRotationUi()
            updateStatusSummary()
            toast("✅ 已新增並設為預設：「${created.name}」")
        }

        btnBatchExpand.setOnClickListener {
            val count = etExpandCount.text.toString().trim().toIntOrNull()
            if (count == null || count !in 1..200) {
                toast("單次擴充人數請輸入 1 ~ 200")
                return@setOnClickListener
            }
            val genderMode = when (spExpandGender.selectedItemPosition) {
                1 -> "female"
                2 -> "male"
                else -> "mixed"
            }
            val prefix = etExpandPrefix.text.toString()
            val added = VoiceRepository.batchExpandVoices(this, count, genderMode, prefix)
            refreshVoiceSpinners(keepSelectedId = VoiceRepository.getSelectedVoiceId(this))
            updateRotationUi()
            updateStatusSummary()
            toast("🎉 已成功擴充 $added 位正常男女音色！")
        }

        btnManageCustom.setOnClickListener { showCustomVoicesDialog() }
    }

    private fun buildTempCustomVoice(): VoicePreset {
        val gender = if (spCustomGender.selectedItemPosition == 1) "male" else "female"
        val eq = eqKeys.getOrElse(spCustomEq.selectedItemPosition) { "neutral" }
        return VoicePreset(
            id = "TEMP",
            gender = gender,
            group = "試聽",
            name = "試聽",
            shortName = "試聽",
            pitch = currentCustomPitch(),
            tract = currentCustomTract(),
            range = currentCustomRange(),
            speed = currentCustomSpeed(),
            cord = currentCustomCord(),
            air = currentCustomAir(),
            eq = eq,
            isCustom = true
        )
    }

    private fun refreshVoiceSpinners(keepSelectedId: String?) {
        val allVoices = VoiceRepository.getAllVoices(this)
        val groups = VoiceRepository.getVoiceGroups(this)
        groupFilterList = listOf("ALL") + groups
        val groupLabels = listOf("全部顯示 (${allVoices.size} 位)") + groups

        spGroupFilter.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            groupLabels
        )
        spGroupFilter.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                val g = groupFilterList.getOrElse(pos) { "ALL" }
                populateVoiceSpinner(g, keepSelectedId)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        populateVoiceSpinner("ALL", keepSelectedId)
        updateStatusSummary()
    }

    private fun populateVoiceSpinner(groupFilter: String, preferredId: String?) {
        val all = VoiceRepository.getAllVoices(this)
        currentGroupVoices = if (groupFilter == "ALL") {
            all
        } else {
            all.filter { it.group == groupFilter }
        }
        val names = currentGroupVoices.map { it.name }
        spVoiceSelect.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            names
        )
        val targetIdx = preferredId?.let { id ->
            currentGroupVoices.indexOfFirst { it.id == id }
        } ?: -1
        if (targetIdx >= 0) {
            spVoiceSelect.setSelection(targetIdx)
        }
        spVoiceSelect.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                val v = currentGroupVoices.getOrNull(pos)
                tvVoiceDesc.text = v?.let { "聲學參數：${it.desc()}" } ?: "聲學參數：--"
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        tvVoiceDesc.text = currentGroupVoices.getOrNull(spVoiceSelect.selectedItemPosition)
            ?.let { "聲學參數：${it.desc()}" } ?: "聲學參數：--"
    }

    private fun getSelectedSpinnerVoice(): VoicePreset? =
        currentGroupVoices.getOrNull(spVoiceSelect.selectedItemPosition)

    private fun previewVoice(voice: VoicePreset, speedMul: Float, airScale: Float, triggerBtn: Button) {
        val sampleText = etPreviewText.text.toString().trim()
            .ifEmpty { "各位聽眾大家好，現在為您示範離線電子書語音朗讀效果，聲音自然清晰。" }
        val oldLabel = triggerBtn.text
        triggerBtn.isEnabled = false
        triggerBtn.text = "⏳ 合成試聽中..."

        bgExecutor.execute {
            val pcm = NativeTtsEngine.synthesizeLongText(
                context = applicationContext,
                rawText = sampleText,
                voice = voice,
                speedMul = speedMul,
                airScale = airScale,
                pauseMs = VoiceRepository.getPauseMs(applicationContext)
            )
            runOnUiThread {
                triggerBtn.isEnabled = true
                triggerBtn.text = oldLabel
                if (pcm.isEmpty()) {
                    toast("試聽合成失敗，請確認模型已載入且文字有效")
                } else {
                    playPcm(pcm)
                }
            }
        }
    }

    private fun playPcm(pcm: ShortArray) {
        stopPlayback()
        try {
            val attr = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(NativeTtsEngine.SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()
            val minBuf = AudioTrack.getMinBufferSize(
                NativeTtsEngine.SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            val track = AudioTrack.Builder()
                .setAudioAttributes(attr)
                .setAudioFormat(format)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(maxOf(minBuf, pcm.size * 2))
                .build()
            track.write(pcm, 0, pcm.size)
            track.play()
            activeTrack = track
        } catch (e: Exception) {
            toast("播放音訊失敗：${e.message}")
        }
    }

    private fun stopPlayback() {
        try {
            activeTrack?.apply {
                if (state == AudioTrack.STATE_INITIALIZED) {
                    stop()
                }
                release()
            }
        } catch (_: Exception) {
        }
        activeTrack = null
    }

    private fun showCustomVoicesDialog() {
        val customs = VoiceRepository.getCustomVoices(this)
        if (customs.isEmpty()) {
            toast("目前尚無自訂或擴充音色（已內建 240 位正常男女音色）")
            return
        }
        val labels = customs.map { "${it.name}\n${it.desc()}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("自訂音色列表 (點選可試聽或刪除)")
            .setItems(labels) { _, which ->
                val target = customs[which]
                AlertDialog.Builder(this)
                    .setTitle(target.shortName)
                    .setMessage(target.desc())
                    .setPositiveButton("🎧 試聽") { _, _ ->
                        previewVoice(target, 1.0f, 1.0f, btnPreviewSelected)
                    }
                    .setNeutralButton("設為預設") { _, _ ->
                        VoiceRepository.setSelectedVoiceId(this, target.id)
                        refreshVoiceSpinners(target.id)
                        updateRotationUi()
                        toast("已設為預設：${target.shortName}")
                    }
                    .setNegativeButton("🗑️ 刪除") { _, _ ->
                        VoiceRepository.deleteCustomVoice(this, target.id)
                        refreshVoiceSpinners(VoiceRepository.getSelectedVoiceId(this))
                        updateRotationUi()
                        toast("已刪除 ${target.id}")
                    }
                    .show()
            }
            .setNeutralButton("清空全部自訂") { _, _ ->
                VoiceRepository.deleteCustomVoice(this, "ALL")
                refreshVoiceSpinners("F25")
                updateRotationUi()
                toast("已清空所有自訂音色（內建 240 位不受影響）")
            }
            .setNegativeButton("關閉", null)
            .show()
    }

    private fun requestNotificationIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
            }
        }
    }

    private fun simpleSeekListener(onChanged: (Int) -> Unit): SeekBar.OnSeekBarChangeListener =
        object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                onChanged(progress)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
