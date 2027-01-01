package com.lvdoutts.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.Random
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class VoicePreset(
    val id: String,
    val gender: String,       // "female" or "male"
    val group: String,
    val name: String,
    val shortName: String,
    val pitch: Float,         // 半音
    val tract: Float,         // 共振峰 / 聲道粗細
    val range: Float,         // 語調起伏（全部 >= 0.86，絕無機器人平調）
    val speed: Float,         // 預設語速
    val cord: Float,          // 聲帶飽滿度
    val air: Float,           // 自然氣流呼吸感
    val eq: String,           // neutral / warm / bright / deep / soft / airy / husky
    val isCustom: Boolean = false
) {
    fun desc(): String = String.format(
        Locale.US,
        "音高%+.1f | 共振峰%.2f | 起伏%.2f | 語速%.2f | 氣流%.2f",
        pitch, tract, range, speed, air
    )

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("gender", gender)
        put("group", group)
        put("name", name)
        put("short_name", shortName)
        put("pitch", pitch.toDouble())
        put("tract", tract.toDouble())
        put("range", range.toDouble())
        put("speed", speed.toDouble())
        put("cord", cord.toDouble())
        put("air", air.toDouble())
        put("eq", eq)
        put("is_custom", isCustom)
    }

    companion object {
        fun fromJson(obj: JSONObject): VoicePreset {
            val id = obj.optString("id", "C001")
            val gender = if (obj.optString("gender") == "male") "male" else "female"
            val eq = obj.optString("eq", "neutral").let {
                if (VoiceRepository.EQ_LABELS.containsKey(it)) it else "neutral"
            }
            val group = obj.optString("group", if (gender == "male") "自訂-男聲" else "自訂-女聲")
            val shortName = obj.optString("short_name", "$id 自訂")
            val name = obj.optString("name", "$id · $shortName (${VoiceRepository.EQ_LABELS[eq]})")
            return VoicePreset(
                id = id,
                gender = gender,
                group = group,
                name = name,
                shortName = shortName,
                pitch = obj.optDouble("pitch", if (gender == "male") -8.0 else 0.0).toFloat(),
                tract = obj.optDouble("tract", if (gender == "male") 0.85 else 1.0).toFloat(),
                range = obj.optDouble("range", 1.05).toFloat(),
                speed = obj.optDouble("speed", 1.0).toFloat(),
                cord = obj.optDouble("cord", 1.0).toFloat(),
                air = obj.optDouble("air", 0.85).toFloat(),
                eq = eq,
                isCustom = true
            )
        }
    }
}

private data class GroupSpec(
    val prefix: String,
    val gender: String,
    val groupName: String,
    val pitchRange: Pair<Double, Double>,
    val tractRange: Pair<Double, Double>,
    val rangeRange: Pair<Double, Double>,
    val speedRange: Pair<Double, Double>,
    val cordRange: Pair<Double, Double>,
    val airRange: Pair<Double, Double>,
    val eqModes: List<String>
)

object VoiceRepository {
    const val ROTATE_MODE_EVERY_N = "every_n"
    const val ROTATE_MODE_DIALOGUE = "dialogue_quote"

    const val POOL_ALL = "all"
    const val POOL_FEMALE = "female"
    const val POOL_MALE = "male"
    const val POOL_CUSTOM_ONLY = "custom_only"

    private const val PREFS_NAME = "lvdou_tts_prefs"
    private const val KEY_SELECTED_VOICE = "selected_voice_id"
    private const val KEY_GLOBAL_SPEED = "global_speed_mul"
    private const val KEY_AIR_SCALE = "global_air_scale"
    private const val KEY_HTTP_PORT = "http_server_port"
    private const val KEY_PAUSE_MS = "sentence_pause_ms"
    private const val KEY_AUTO_T2S = "auto_t2s_enabled"

    // 多主播自動輪播與小說對話換角設定
    private const val KEY_ROTATION_ENABLED = "rotation_enabled"
    private const val KEY_ROTATION_MODE = "rotation_mode"
    private const val KEY_ROTATION_EVERY_N = "rotation_every_n"
    private const val KEY_ROTATION_POOL_MODE = "rotation_pool_mode"

    private const val CUSTOM_VOICES_FILENAME = "custom_voices.json"

    val EQ_LABELS: LinkedHashMap<String, String> = linkedMapOf(
        "neutral" to "清澈原聲",
        "warm" to "溫潤護耳",
        "bright" to "播音清晰",
        "deep" to "厚實飽滿",
        "soft" to "柔和輕甜",
        "airy" to "輕柔空氣感",
        "husky" to "微啞磁性"
    )

    // 20 大真實正常人聲群組 × 每組 12 位 = 240 位預設正常男女音色（120 女 + 120 男，絕無機器人聲）
    private val GROUP_SPECS = listOf(
        // 女聲 10 大群組（120 位）
        GroupSpec("F", "female", "女-清亮甜美",  1.6 to 3.3,   1.03 to 1.11, 0.98 to 1.20, 0.98 to 1.08, 1.00 to 1.10, 0.50 to 0.76, listOf("bright", "neutral")),
        GroupSpec("F", "female", "女-清新氣音",  0.8 to 2.5,   1.01 to 1.07, 0.94 to 1.16, 0.94 to 1.04, 0.82 to 0.94, 1.05 to 1.45, listOf("airy", "soft")),
        GroupSpec("F", "female", "女-標準播音", -0.6 to 0.9,   0.98 to 1.03, 1.00 to 1.22, 0.96 to 1.06, 1.00 to 1.12, 0.60 to 0.88, listOf("bright", "neutral")),
        GroupSpec("F", "female", "女-溫柔鄰家", -0.2 to 1.4,   0.99 to 1.05, 0.95 to 1.15, 0.93 to 1.02, 0.92 to 1.04, 0.85 to 1.18, listOf("warm", "soft")),
        GroupSpec("F", "female", "女-知性輕熟", -2.0 to -0.5,  0.94 to 0.99, 0.92 to 1.14, 0.93 to 1.02, 1.00 to 1.12, 0.58 to 0.86, listOf("warm", "neutral")),
        GroupSpec("F", "female", "女-慵懶微氣", -1.8 to 0.2,   0.96 to 1.02, 0.88 to 1.08, 0.88 to 0.97, 0.76 to 0.90, 1.20 to 1.55, listOf("airy", "warm")),
        GroupSpec("F", "female", "女-端莊御姐", -3.4 to -1.8,  0.91 to 0.96, 0.90 to 1.12, 0.91 to 1.00, 1.04 to 1.16, 0.55 to 0.82, listOf("deep", "warm")),
        GroupSpec("F", "female", "女-磁性女中音", -3.8 to -2.1, 0.90 to 0.95, 0.92 to 1.14, 0.90 to 0.99, 0.84 to 0.98, 0.95 to 1.35, listOf("husky", "warm")),
        GroupSpec("F", "female", "女-活潑語速",  0.5 to 2.6,   1.00 to 1.07, 1.05 to 1.24, 1.04 to 1.14, 0.96 to 1.08, 0.65 to 0.95, listOf("bright", "soft")),
        GroupSpec("F", "female", "女-舒緩慢讀", -1.5 to 0.4,   0.96 to 1.02, 0.90 to 1.10, 0.86 to 0.94, 0.88 to 1.00, 0.90 to 1.25, listOf("warm", "airy")),

        // 男聲 10 大群組（120 位）
        GroupSpec("M", "male",   "男-陽光少年",  -6.2 to -4.6,  0.88 to 0.92, 0.96 to 1.18, 0.98 to 1.08, 1.02 to 1.14, 0.55 to 0.82, listOf("bright", "neutral")),
        GroupSpec("M", "male",   "男-輕氣青年",  -6.8 to -5.0,  0.87 to 0.91, 0.92 to 1.14, 0.94 to 1.04, 0.84 to 0.96, 1.00 to 1.38, listOf("airy", "soft")),
        GroupSpec("M", "male",   "男-爽朗標準",  -7.6 to -6.1,  0.85 to 0.89, 0.95 to 1.16, 0.96 to 1.06, 1.02 to 1.14, 0.60 to 0.88, listOf("neutral", "bright")),
        GroupSpec("M", "male",   "男-溫潤書生",  -8.2 to -6.6,  0.84 to 0.88, 0.92 to 1.14, 0.91 to 1.00, 0.90 to 1.02, 0.88 to 1.20, listOf("warm", "airy")),
        GroupSpec("M", "male",   "男-穩重說書",  -8.9 to -7.4,  0.83 to 0.87, 0.96 to 1.20, 0.92 to 1.02, 1.04 to 1.16, 0.55 to 0.82, listOf("neutral", "warm")),
        GroupSpec("M", "male",   "男-微啞滄桑",  -9.4 to -7.6,  0.82 to 0.86, 0.88 to 1.10, 0.88 to 0.98, 0.80 to 0.94, 1.15 to 1.55, listOf("husky", "deep")),
        GroupSpec("M", "male",   "男-磁性熟男", -10.2 to -8.6,  0.81 to 0.85, 0.90 to 1.12, 0.90 to 1.00, 1.02 to 1.14, 0.68 to 1.00, listOf("warm", "deep")),
        GroupSpec("M", "male",   "男-氣感霸總", -10.6 to -8.9,  0.80 to 0.84, 0.87 to 1.08, 0.88 to 0.97, 0.82 to 0.95, 1.05 to 1.42, listOf("husky", "airy")),
        GroupSpec("M", "male",   "男-沉穩大叔", -11.4 to -9.8,  0.79 to 0.83, 0.88 to 1.08, 0.88 to 0.98, 1.06 to 1.18, 0.50 to 0.78, listOf("deep", "warm")),
        GroupSpec("M", "male",   "男-舒緩長者", -10.8 to -9.1,  0.80 to 0.84, 0.86 to 1.06, 0.84 to 0.92, 0.86 to 0.98, 0.95 to 1.30, listOf("warm", "husky"))
    )

    private val lock = Any()
    private val builtinList: List<VoicePreset> by lazy { buildBuiltinVoices() }
    private var cachedCustom: MutableList<VoicePreset>? = null

    // 執行期輪播狀態（跨閱讀器句子連續計數，確保「每 N 句換人」生效）
    private val rotationLock = Any()
    private val rotationRng = Random()
    private var everyNCounter = 0
    private var activeRotatedVoice: VoicePreset? = null
    private var lastDialogueVoice: VoicePreset? = null

    private fun halton(index: Int, base: Int): Double {
        var f = 1.0
        var r = 0.0
        var i = index
        while (i > 0) {
            f /= base
            r += f * (i % base)
            i /= base
        }
        return r
    }

    private fun lerp(a: Double, b: Double, t: Double): Double = a + (b - a) * t
    private fun round2(v: Double): Float = ((v * 100.0).roundToInt() / 100.0).toFloat()
    private fun round3(v: Double): Float = ((v * 1000.0).roundToInt() / 1000.0).toFloat()

    private fun buildBuiltinVoices(): List<VoicePreset> {
        val list = ArrayList<VoicePreset>(240)
        var fIdx = 0
        var mIdx = 0
        GROUP_SPECS.forEachIndexed { gIdx, spec ->
            for (k in 0 until 12) {
                val seedI = gIdx * 12 + k + 1
                val vid = if (spec.prefix == "F") {
                    fIdx += 1
                    String.format(Locale.US, "F%02d", fIdx)
                } else {
                    mIdx += 1
                    String.format(Locale.US, "M%02d", mIdx)
                }

                val uBase = (k + 0.5) / 12.0
                val u1 = min(1.0, max(0.0, uBase * 0.76 + halton(seedI, 2) * 0.24))
                val u2 = halton(seedI, 3)
                val u3 = halton(seedI, 5)
                val u4 = halton(seedI, 7)
                val u5 = halton(seedI, 11)

                val eq = spec.eqModes[k % spec.eqModes.size]
                val numTag = String.format(Locale.US, "%02d", k + 1)

                list.add(
                    VoicePreset(
                        id = vid,
                        gender = spec.gender,
                        group = spec.groupName,
                        name = "$vid · ${spec.groupName} #$numTag (${EQ_LABELS[eq]})",
                        shortName = "$vid ${spec.groupName}#$numTag",
                        pitch = round2(lerp(spec.pitchRange.first, spec.pitchRange.second, u1)),
                        tract = round3(lerp(spec.tractRange.first, spec.tractRange.second, 0.65 * u1 + 0.35 * u2)),
                        range = round3(lerp(spec.rangeRange.first, spec.rangeRange.second, u3)),
                        speed = round3(lerp(spec.speedRange.first, spec.speedRange.second, u4)),
                        cord = round3(lerp(spec.cordRange.first, spec.cordRange.second, u5)),
                        air = round3(lerp(spec.airRange.first, spec.airRange.second, (u2 + u5) * 0.5)),
                        eq = eq,
                        isCustom = false
                    )
                )
            }
        }
        return list
    }

    private fun customFile(context: Context): File =
        File(context.applicationContext.filesDir, CUSTOM_VOICES_FILENAME)

    private fun loadCustomLocked(context: Context): MutableList<VoicePreset> {
        cachedCustom?.let { return it }
        val result = mutableListOf<VoicePreset>()
        val file = customFile(context)
        if (file.isFile) {
            try {
                val arr = JSONArray(file.readText(Charsets.UTF_8))
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    result.add(VoicePreset.fromJson(obj))
                }
            } catch (_: Exception) {
            }
        }
        cachedCustom = result
        return result
    }

    private fun saveCustomLocked(context: Context, list: List<VoicePreset>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        customFile(context).writeText(arr.toString(2), Charsets.UTF_8)
    }

    private fun nextCustomNumber(existing: List<VoicePreset>): Int {
        var maxNum = 0
        val regex = Regex("^C(\\d+)$")
        for (v in existing) {
            val m = regex.matchEntire(v.id) ?: continue
            val n = m.groupValues[1].toIntOrNull() ?: continue
            if (n > maxNum) maxNum = n
        }
        return maxNum + 1
    }

    fun getBuiltinVoices(): List<VoicePreset> = builtinList

    fun getCustomVoices(context: Context): List<VoicePreset> = synchronized(lock) {
        loadCustomLocked(context).toList()
    }

    fun getAllVoices(context: Context): List<VoicePreset> = synchronized(lock) {
        builtinList + loadCustomLocked(context)
    }

    fun getVoiceGroups(context: Context): List<String> =
        getAllVoices(context).map { it.group }.distinct()

    fun findVoice(context: Context, id: String?): VoicePreset {
        val all = getAllVoices(context)
        if (!id.isNullOrBlank()) {
            all.firstOrNull { it.id.equals(id.trim(), ignoreCase = true) }?.let { return it }
        }
        return builtinList.firstOrNull { it.id == "F25" } ?: builtinList.first()
    }

    // ---- 智慧跨組／跨性別輪播挑聲 ----
    fun getRotationPool(context: Context, excludeId: String? = null): List<VoicePreset> {
        val all = getAllVoices(context)
        val filtered = when (getRotationPoolMode(context)) {
            POOL_FEMALE -> all.filter { it.gender == "female" }
            POOL_MALE -> all.filter { it.gender == "male" }
            POOL_CUSTOM_ONLY -> all.filter { it.isCustom }.ifEmpty { all }
            else -> all
        }.ifEmpty { all }

        if (excludeId.isNullOrBlank() || filtered.size <= 1) return filtered
        return filtered.filter { it.id != excludeId }.ifEmpty { filtered }
    }

    private fun pickDistinctVoiceLocked(pool: List<VoicePreset>, lastVoice: VoicePreset?): VoicePreset {
        if (pool.size <= 1) return pool.first()
        if (lastVoice == null) return pool[rotationRng.nextInt(pool.size)]

        val diffGender = pool.filter { it.gender != lastVoice.gender }
        val diffGroup = pool.filter { it.group != lastVoice.group }
        if (diffGender.isNotEmpty() && rotationRng.nextDouble() < 0.65) {
            return diffGender[rotationRng.nextInt(diffGender.size)]
        }
        if (diffGroup.isNotEmpty()) {
            return diffGroup[rotationRng.nextInt(diffGroup.size)]
        }
        val others = pool.filter { it.id != lastVoice.id }.ifEmpty { pool }
        return others[rotationRng.nextInt(others.size)]
    }

    /** 每 N 句輪播模式下取得下一句應使用的主播音色 */
    fun nextVoiceForEveryN(context: Context): VoicePreset = synchronized(rotationLock) {
        val pool = getRotationPool(context)
        val everyN = getRotationEveryN(context)
        val current = activeRotatedVoice
        if (current == null || pool.none { it.id == current.id } || everyNCounter >= everyN) {
            val next = pickDistinctVoiceLocked(pool, current)
            activeRotatedVoice = next
            everyNCounter = 1
            next
        } else {
            everyNCounter += 1
            current
        }
    }

    /** 小說對話模式下取得角色音色（自動避開旁白與上一位對話角色） */
    fun nextVoiceForDialogue(context: Context, narratorVoice: VoicePreset): VoicePreset =
        synchronized(rotationLock) {
            val pool = getRotationPool(context, excludeId = narratorVoice.id)
            val next = pickDistinctVoiceLocked(pool, lastDialogueVoice ?: narratorVoice)
            lastDialogueVoice = next
            next
        }

    fun getCurrentLastDialogueOrFallback(context: Context, narratorVoice: VoicePreset): VoicePreset =
        synchronized(rotationLock) {
            lastDialogueVoice ?: nextVoiceForDialogue(context, narratorVoice)
        }

    fun resetRotation() = synchronized(rotationLock) {
        everyNCounter = 0
        activeRotatedVoice = null
        lastDialogueVoice = null
    }

    fun addCustomVoice(
        context: Context,
        rawName: String,
        gender: String,
        pitch: Float,
        tract: Float,
        range: Float,
        speed: Float,
        cord: Float,
        air: Float,
        eq: String
    ): VoicePreset = synchronized(lock) {
        val existing = loadCustomLocked(context)
        val num = nextCustomNumber(existing)
        val vid = String.format(Locale.US, "C%03d", num)
        val g = if (gender == "male") "male" else "female"
        val gLabel = if (g == "male") "自訂-男聲" else "自訂-女聲"
        val safeEq = if (EQ_LABELS.containsKey(eq)) eq else "neutral"
        val dispName = rawName.trim().ifEmpty {
            "自訂${if (g == "male") "男" else "女"}聲 #${String.format(Locale.US, "%03d", num)}"
        }

        val voice = VoicePreset(
            id = vid,
            gender = g,
            group = gLabel,
            name = "$vid · $dispName (${EQ_LABELS[safeEq]})",
            shortName = "$vid $dispName",
            pitch = pitch.coerceIn(-13f, 5f),
            tract = tract.coerceIn(0.75f, 1.20f),
            range = range.coerceIn(0.80f, 1.35f),
            speed = speed.coerceIn(0.75f, 1.35f),
            cord = cord.coerceIn(0.65f, 1.35f),
            air = air.coerceIn(0.15f, 2.00f),
            eq = safeEq,
            isCustom = true
        )
        existing.add(voice)
        saveCustomLocked(context, existing)
        voice
    }

    fun batchExpandVoices(
        context: Context,
        count: Int,
        genderMode: String = "mixed",
        prefixRaw: String = "擴充"
    ): Int = synchronized(lock) {
        val safeCount = count.coerceIn(1, 200)
        val prefix = prefixRaw.trim().ifEmpty { "擴充" }.take(12)
        val existing = loadCustomLocked(context)
        val startNum = nextCustomNumber(existing)
        val femaleSpecs = GROUP_SPECS.filter { it.gender == "female" }
        val maleSpecs = GROUP_SPECS.filter { it.gender == "male" }

        for (i in 0 until safeCount) {
            val curNum = startNum + i
            val vid = String.format(Locale.US, "C%03d", curNum)
            val useFemale = when (genderMode) {
                "female" -> true
                "male" -> false
                else -> (i % 2 == 0)
            }
            val specs = if (useFemale) femaleSpecs else maleSpecs
            val spec = specs[(curNum + i) % specs.size]
            val seedI = curNum * 13 + 700
            val u1 = halton(seedI, 2)
            val u2 = halton(seedI, 3)
            val u3 = halton(seedI, 5)
            val u4 = halton(seedI, 7)
            val u5 = halton(seedI, 11)
            val eq = spec.eqModes[curNum % spec.eqModes.size]
            val gLabel = if (useFemale) "自訂-女聲" else "自訂-男聲"
            val shortTag = "$prefix-${spec.groupName.substringAfter('-')}"
            val numTag = String.format(Locale.US, "%03d", curNum)

            existing.add(
                VoicePreset(
                    id = vid,
                    gender = spec.gender,
                    group = gLabel,
                    name = "$vid · $shortTag #$numTag (${EQ_LABELS[eq]})",
                    shortName = "$vid $shortTag",
                    pitch = round2(lerp(spec.pitchRange.first, spec.pitchRange.second, u1)),
                    tract = round3(lerp(spec.tractRange.first, spec.tractRange.second, 0.6 * u1 + 0.4 * u2)),
                    range = round3(lerp(spec.rangeRange.first, spec.rangeRange.second, u3)),
                    speed = round3(lerp(spec.speedRange.first, spec.speedRange.second, u4)),
                    cord = round3(lerp(spec.cordRange.first, spec.cordRange.second, u5)),
                    air = round3(lerp(spec.airRange.first, spec.airRange.second, (u2 + u5) * 0.5)),
                    eq = eq,
                    isCustom = true
                )
            )
        }
        saveCustomLocked(context, existing)
        safeCount
    }

    fun deleteCustomVoice(context: Context, id: String): Boolean = synchronized(lock) {
        val existing = loadCustomLocked(context)
        val removed = if (id == "ALL") {
            val hadAny = existing.isNotEmpty()
            existing.clear()
            hadAny
        } else {
            existing.removeAll { it.id == id }
        }
        if (removed) {
            saveCustomLocked(context, existing)
            resetRotation()
            if (getSelectedVoiceId(context) == id || (id == "ALL" && getSelectedVoiceId(context).startsWith("C"))) {
                setSelectedVoiceId(context, "F25")
            }
        }
        removed
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getSelectedVoiceId(context: Context): String =
        prefs(context).getString(KEY_SELECTED_VOICE, "F25") ?: "F25"

    fun setSelectedVoiceId(context: Context, id: String) {
        prefs(context).edit().putString(KEY_SELECTED_VOICE, id).apply()
    }

    fun getGlobalSpeed(context: Context): Float =
        prefs(context).getFloat(KEY_GLOBAL_SPEED, 1.0f).coerceIn(0.6f, 1.6f)

    fun setGlobalSpeed(context: Context, speed: Float) {
        prefs(context).edit().putFloat(KEY_GLOBAL_SPEED, speed.coerceIn(0.6f, 1.6f)).apply()
    }

    fun getAirScale(context: Context): Float =
        prefs(context).getFloat(KEY_AIR_SCALE, 1.0f).coerceIn(0.4f, 1.6f)

    fun setAirScale(context: Context, scale: Float) {
        prefs(context).edit().putFloat(KEY_AIR_SCALE, scale.coerceIn(0.4f, 1.6f)).apply()
    }

    fun getHttpPort(context: Context): Int =
        prefs(context).getInt(KEY_HTTP_PORT, 8765).coerceIn(1024, 65535)

    fun setHttpPort(context: Context, port: Int) {
        prefs(context).edit().putInt(KEY_HTTP_PORT, port.coerceIn(1024, 65535)).apply()
    }

    fun getPauseMs(context: Context): Int =
        prefs(context).getInt(KEY_PAUSE_MS, 180).coerceIn(0, 800)

    fun setPauseMs(context: Context, ms: Int) {
        prefs(context).edit().putInt(KEY_PAUSE_MS, ms.coerceIn(0, 800)).apply()
    }

    fun isAutoT2sEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_T2S, true)

    fun setAutoT2sEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_T2S, enabled).apply()
    }

    // ---- 輪播與對話換角設定讀寫 ----
    fun isRotationEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ROTATION_ENABLED, false)

    fun setRotationEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ROTATION_ENABLED, enabled).apply()
        resetRotation()
    }

    fun getRotationMode(context: Context): String =
        prefs(context).getString(KEY_ROTATION_MODE, ROTATE_MODE_DIALOGUE) ?: ROTATE_MODE_DIALOGUE

    fun setRotationMode(context: Context, mode: String) {
        val safe = if (mode == ROTATE_MODE_EVERY_N) ROTATE_MODE_EVERY_N else ROTATE_MODE_DIALOGUE
        prefs(context).edit().putString(KEY_ROTATION_MODE, safe).apply()
        resetRotation()
    }

    fun getRotationEveryN(context: Context): Int =
        prefs(context).getInt(KEY_ROTATION_EVERY_N, 3).coerceIn(1, 50)

    fun setRotationEveryN(context: Context, n: Int) {
        prefs(context).edit().putInt(KEY_ROTATION_EVERY_N, n.coerceIn(1, 50)).apply()
        resetRotation()
    }

    fun getRotationPoolMode(context: Context): String =
        prefs(context).getString(KEY_ROTATION_POOL_MODE, POOL_ALL) ?: POOL_ALL

    fun setRotationPoolMode(context: Context, poolMode: String) {
        val safe = when (poolMode) {
            POOL_FEMALE, POOL_MALE, POOL_CUSTOM_ONLY -> poolMode
            else -> POOL_ALL
        }
        prefs(context).edit().putString(KEY_ROTATION_POOL_MODE, safe).apply()
        resetRotation()
    }
}
