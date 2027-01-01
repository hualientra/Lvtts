package com.lvdoutts.app

import android.content.Context
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import kotlin.math.min

object TextProcessor {
    private val dictLock = Any()
    @Volatile
    private var dictsLoaded = false
    private val phraseMap = HashMap<String, String>(4096)
    private val charMap = HashMap<Int, String>(8192)
    private var maxPhraseLen = 1

    private val QUOTE_REGEX = Regex("([「『“][^」』”\\n]{1,500}[」』”])")

    private fun ensureDictsLoaded(context: Context) {
        if (dictsLoaded) return
        synchronized(dictLock) {
            if (dictsLoaded) return
            val assets = context.applicationContext.assets

            // 1. 載入 OpenCC 詞組繁轉簡字典（優先匹配）
            try {
                BufferedReader(InputStreamReader(assets.open("t2s/TSPhrases.txt"), Charsets.UTF_8)).use { br ->
                    var line: String?
                    while (br.readLine().also { line = it } != null) {
                        val s = line ?: continue
                        if (s.isEmpty() || s.startsWith("#")) continue
                        val tab = s.indexOf('\t')
                        if (tab <= 0 || tab >= s.length - 1) continue
                        val key = s.substring(0, tab)
                        val rawVal = s.substring(tab + 1)
                        val sp = rawVal.indexOf(' ')
                        val firstVal = if (sp > 0) rawVal.substring(0, sp) else rawVal
                        if (firstVal.isNotEmpty()) {
                            phraseMap[key] = firstVal
                            if (key.length > maxPhraseLen) {
                                maxPhraseLen = key.length
                            }
                        }
                    }
                }
            } catch (_: Exception) {
            }

            // 2. 載入 OpenCC 單字繁轉簡字典
            try {
                BufferedReader(InputStreamReader(assets.open("t2s/TSCharacters.txt"), Charsets.UTF_8)).use { br ->
                    var line: String?
                    while (br.readLine().also { line = it } != null) {
                        val s = line ?: continue
                        if (s.isEmpty() || s.startsWith("#")) continue
                        val tab = s.indexOf('\t')
                        if (tab <= 0 || tab >= s.length - 1) continue
                        val key = s.substring(0, tab)
                        val rawVal = s.substring(tab + 1)
                        val sp = rawVal.indexOf(' ')
                        val firstVal = if (sp > 0) rawVal.substring(0, sp) else rawVal
                        if (key.isNotEmpty() && firstVal.isNotEmpty()) {
                            charMap[key.codePointAt(0)] = firstVal
                        }
                    }
                }
            } catch (_: Exception) {
            }

            dictsLoaded = true
        }
    }

    /** 離線繁體轉簡體（供芝麻 G2P 詞庫獲得最高多音字準確率） */
    fun toSimplified(context: Context, input: String): String {
        if (input.isEmpty()) return ""
        ensureDictsLoaded(context)
        if (phraseMap.isEmpty() && charMap.isEmpty()) return input

        val n = input.length
        val sb = StringBuilder(n)
        var i = 0
        while (i < n) {
            var matched = false
            if (phraseMap.isNotEmpty()) {
                val upper = min(maxPhraseLen, n - i)
                for (len in upper downTo 2) {
                    val sub = input.substring(i, i + len)
                    val rep = phraseMap[sub]
                    if (rep != null) {
                        sb.append(rep)
                        i += len
                        matched = true
                        break
                    }
                }
            }
            if (!matched) {
                val cp = input.codePointAt(i)
                val step = Character.charCount(cp)
                val rep = charMap[cp]
                if (rep != null) {
                    sb.append(rep)
                } else {
                    sb.append(input, i, i + step)
                }
                i += step
            }
        }
        return sb.toString()
    }

    /** 電子書文字淨化（沿用朋友範例規則，保留數字、百分號與常見英文縮寫） */
    fun cleanText(raw: String): String {
        if (raw.isBlank()) return ""

        // 全形轉半形
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            val code = ch.code
            when {
                code == 0x3000 -> sb.append(' ')
                code in 0xFF01..0xFF5E -> sb.append((code - 0xFEE0).toChar())
                else -> sb.append(ch)
            }
        }
        var s = sb.toString()

        s = s.replace('﹑', '、')
            .replace('﹐', '，')
            .replace('﹒', '。')
            .replace('﹔', '；')
            .replace('﹕', '：')
            .replace('﹖', '？')
            .replace('﹗', '！')
            .replace('·', ' ')
            .replace('・', ' ')
            .replace('•', ' ')
            .replace('‧', ' ')
            .replace('●', ' ')

        // 移除網址與多餘符號
        s = s.replace(Regex("(?i)\\b[a-zA-Z0-9_-]+\\.(com|cn|co|net|org|cc|tv|xyz|top|me|info)\\b"), "")
        s = s.replace(Regex("(?<=[\\u4e00-\\u9fa5])\\s+(?=[\\u4e00-\\u9fa5])"), "")
        s = s.replace(Regex("(?<=\\d),(?=\\d)"), "")

        s = s.replace("?", "？")
            .replace("!", "！")
            .replace(";", "；")
            .replace(":", "：")
            .replace(Regex("(?<![0-9])\\.(?![0-9])"), "。")
            .replace(",", "，")

        s = s.replace(Regex("[—―─]+|-{2,}"), "，")
            .replace("……", "，")
            .replace("…", "，")
            .replace("~", "，")
            .replace("～", "，")
            .replace(Regex("[\"“”‘’'「」『』《》〈〉（）()【】\\[\\]{}*#@$^&\\\\/|`_+=]"), "")

        s = s.replace(Regex("[。！？，、；：\\s]{2,}")) { m ->
            val g = m.value
            when {
                '？' in g -> "？"
                '！' in g -> "！"
                '。' in g -> "。"
                '；' in g -> "；"
                else -> "，"
            }
        }

        s = s.replace(Regex("\\s+"), " ").trim()
        s = s.replace(Regex("^[，,、。！？；：\\s]+"), "")
        s = s.replace(Regex("[，,、：:;；\\s]+$"), "。")
        return s.trim()
    }

    private fun hasPronounceableChar(s: String): Boolean {
        for (ch in s) {
            if (ch in '\u4e00'..'\u9fff' || ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9') {
                return true
            }
        }
        return false
    }

    /** 將長段落切分成自然流暢的短句，降低延遲、避免斷氣 */
    fun splitIntoChunks(rawText: String, maxChars: Int = 45): List<String> {
        val cleaned = cleanText(rawText)
        if (cleaned.isEmpty() || !hasPronounceableChar(cleaned)) return emptyList()

        val result = mutableListOf<String>()
        val majorParts = splitKeepPunct(cleaned, Regex("[。！？；\\n]+"))
        val softLimit = (maxChars * 1.25f).toInt()

        for (part in majorParts) {
            val trimmed = part.trim()
            if (trimmed.isEmpty() || !hasPronounceableChar(trimmed)) continue

            if (trimmed.length <= softLimit) {
                result.add(trimmed)
                continue
            }

            val minorParts = splitKeepPunct(trimmed, Regex("[，,、]+"))
            var buf = StringBuilder()
            for (sub in minorParts) {
                if (sub.isEmpty()) continue
                if (buf.isEmpty()) {
                    buf.append(sub)
                } else if (buf.length + sub.length <= maxChars) {
                    buf.append(sub)
                } else {
                    val chunk = buf.toString().trim()
                    if (hasPronounceableChar(chunk)) result.add(chunk)
                    buf = StringBuilder(sub)
                }
            }
            if (buf.isNotEmpty()) {
                val tail = buf.toString().trim()
                if (hasPronounceableChar(tail)) result.add(tail)
            }
        }

        val safeFinal = mutableListOf<String>()
        val hardLimit = (maxChars * 1.8f).toInt().coerceAtLeast(60)
        for (s in result) {
            if (s.length <= hardLimit) {
                safeFinal.add(s)
            } else {
                var idx = 0
                while (idx < s.length) {
                    val end = min(s.length, idx + maxChars)
                    val piece = s.substring(idx, end).trim()
                    if (hasPronounceableChar(piece)) safeFinal.add(piece)
                    idx = end
                }
            }
        }
        return safeFinal
    }

    /** 依引號「」/『』/“”標記旁白與對話：Pair(句子, 是否為角色對話) */
    fun splitIntoTaggedChunks(
        rawText: String,
        maxChars: Int = 45,
        tagDialogue: Boolean = false
    ): List<Pair<String, Boolean>> {
        if (!tagDialogue) {
            return splitIntoChunks(rawText, maxChars).map { it to false }
        }

        val tagged = mutableListOf<Pair<String, Boolean>>()
        var lastEnd = 0
        for (m in QUOTE_REGEX.findAll(rawText)) {
            if (m.range.first > lastEnd) {
                val narration = rawText.substring(lastEnd, m.range.first)
                for (sent in splitIntoChunks(narration, maxChars)) {
                    tagged.add(sent to false)
                }
            }
            val dlg = m.value
            for (sent in splitIntoChunks(dlg, maxChars)) {
                tagged.add(sent to true)
            }
            lastEnd = m.range.last + 1
        }
        if (lastEnd < rawText.length) {
            val tail = rawText.substring(lastEnd)
            for (sent in splitIntoChunks(tail, maxChars)) {
                tagged.add(sent to false)
            }
        }
        return tagged
    }

    private fun splitKeepPunct(text: String, delimRegex: Regex): List<String> {
        val out = mutableListOf<String>()
        var lastEnd = 0
        for (m in delimRegex.findAll(text)) {
            val segment = text.substring(lastEnd, m.range.last + 1).trim()
            if (segment.isNotEmpty()) out.add(segment)
            lastEnd = m.range.last + 1
        }
        if (lastEnd < text.length) {
            val rest = text.substring(lastEnd).trim()
            if (rest.isNotEmpty()) out.add(rest)
        }
        return out
    }

    /** 16-bit PCM ShortArray -> Little-Endian ByteArray */
    fun pcm16ToByteArray(samples: ShortArray): ByteArray {
        val bytes = ByteArray(samples.size * 2)
        var j = 0
        for (s in samples) {
            val v = s.toInt()
            bytes[j++] = (v and 0xFF).toByte()
            bytes[j++] = ((v ushr 8) and 0xFF).toByte()
        }
        return bytes
    }

    /** 將 16-bit PCM 封裝成標準 24kHz 單聲道 WAV 檔案位元組 */
    fun buildWavBytes(samples: ShortArray, sampleRate: Int = 24000): ByteArray {
        val dataSize = samples.size * 2
        val byteRate = sampleRate * 2
        val totalSize = 36 + dataSize

        val out = ByteArrayOutputStream(44 + dataSize)
        fun writeAscii(str: String) {
            out.write(str.toByteArray(Charsets.US_ASCII))
        }
        fun writeIntLE(v: Int) {
            out.write(v and 0xFF)
            out.write((v ushr 8) and 0xFF)
            out.write((v ushr 16) and 0xFF)
            out.write((v ushr 24) and 0xFF)
        }
        fun writeShortLE(v: Int) {
            out.write(v and 0xFF)
            out.write((v ushr 8) and 0xFF)
        }

        writeAscii("RIFF")
        writeIntLE(totalSize)
        writeAscii("WAVEfmt ")
        writeIntLE(16)
        writeShortLE(1)          // PCM
        writeShortLE(1)          // mono
        writeIntLE(sampleRate)
        writeIntLE(byteRate)
        writeShortLE(2)          // block align
        writeShortLE(16)         // bits per sample
        writeAscii("data")
        writeIntLE(dataSize)
        out.write(pcm16ToByteArray(samples))
        return out.toByteArray()
    }
}
