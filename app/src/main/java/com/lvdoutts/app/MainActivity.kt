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
        setupCustomStudio()
        setupListeners()
        refreshVoiceSpinners(keepSelectedId = VoiceRepository.getSelectedVoiceId(this))
        updateHttpUi()
        initEngineInBackground()
    }

    override fun onResume() {
        super.onResume()
        updateHttpUi()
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
        tvStatusSummary.text =
            "總計 ${all.size} 位正常男女音色（內建 $builtin + 自訂 $custom）\n目前預設朗讀音色：${sel.shortName}"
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
        // 全域語速倍率 0.60 ~ 1.50
        val initSpeed = VoiceRepository.getGlobalSpeed(this)
        sbGlobalSpeed.max = 90
        sbGlobalSpeed.progress = ((initSpeed - 0.60f) * 100f).roundToInt().coerceIn(0, 90)
        tvGlobalSpeed.text = String.format(Locale.US, "全域語速倍率：%.2fx", initSpeed)
        sbGlobalSpeed.setOnSeekBarChangeListener(simpleSeekListener { p ->
            val v = 0.60f + p * 0.01f
            tvGlobalSpeed.text = String.format(Locale.US, "全域語速倍率：%.2fx", v)
            VoiceRepository.setGlobalSpeed(this, v)
        })

        // 全域氣流比例 0.50 ~ 1.50
        val initAir = VoiceRepository.getAirScale(this)
        sbGlobalAir.max = 100
        sbGlobalAir.progress = ((initAir - 0.50f) * 100f).roundToInt().coerceIn(0, 100)
        tvGlobalAir.text = String.format(Locale.US, "氣流呼吸質感：%.2fx", initAir)
        sbGlobalAir.setOnSeekBarChangeListener(simpleSeekListener { p ->
            val v = 0.50f + p * 0.01f
            tvGlobalAir.text = String.format(Locale.US, "氣流呼吸質感：%.2fx", v)
            VoiceRepository.setAirScale(this, v)
        })

        // 句間停頓 0 ~ 500 ms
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

        sbPitch.max = 32   // -12.0 ~ +4.0 (0.5 step)
        sbTract.max = 37   // 0.78 ~ 1.15 (0.01 step)
        sbRange.max = 9    // 0.85 ~ 1.30 (0.05 step)
        sbSpeed.max = 20   // 0.82 ~ 1.22 (0.02 step)
        sbCord.max = 26    // 0.72 ~ 1.24 (0.02 step)
        sbAir.max = 31     // 0.25 ~ 1.80 (0.05 step)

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
            updateStatusSummary()
            toast("已將「${voice.shortName}」設為靜讀天下 / 閱讀預設朗讀音色！")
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
                        toast("已設為預設：${target.shortName}")
                    }
                    .setNegativeButton("🗑️ 刪除") { _, _ ->
                        VoiceRepository.deleteCustomVoice(this, target.id)
                        refreshVoiceSpinners(VoiceRepository.getSelectedVoiceId(this))
                        toast("已刪除 ${target.id}")
                    }
                    .show()
            }
            .setNeutralButton("清空全部自訂") { _, _ ->
                VoiceRepository.deleteCustomVoice(this, "ALL")
                refreshVoiceSpinners("F25")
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