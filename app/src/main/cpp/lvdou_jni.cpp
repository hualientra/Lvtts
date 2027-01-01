#include <jni.h>
#include <android/log.h>

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <mutex>
#include <string>
#include <vector>

#include "wasm3.h"

// 直接引入官方 src/lvdou.cpp（將其 CLI main 改名避免衝突，日後自動更新不需修改官方檔）
#define main lvdou_cli_unused_main
#include "lvdou.cpp"
#undef main

#define LOG_TAG "LvdouTTS-Native"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace lvdou_jni {

constexpr double TWO_PI = 6.28318530717958647692;
constexpr float LO_LF0 = -1.38629436f;   // ln(55 / 220)
constexpr float HI_LF0 =  1.51412773f;   // ln(1000 / 220)
constexpr float SEMI   =  0.057762265f;  // ln(2) / 12

// ---- 雙二階濾波器 (RBJ Audio EQ Cookbook)：極速、零記憶體配置、自然音色塑形 ----
struct Biquad {
    float b0 = 1.0f, b1 = 0.0f, b2 = 0.0f;
    float a1 = 0.0f, a2 = 0.0f;
    float z1 = 0.0f, z2 = 0.0f;

    void reset() { z1 = z2 = 0.0f; }

    void setHighPass(float freq, float q) {
        double w0 = TWO_PI * freq / SR;
        double cw = std::cos(w0), sw = std::sin(w0);
        double alpha = sw / (2.0 * q);
        double a0 = 1.0 + alpha;
        b0 = static_cast<float>(((1.0 + cw) * 0.5) / a0);
        b1 = static_cast<float>((-(1.0 + cw)) / a0);
        b2 = b0;
        a1 = static_cast<float>((-2.0 * cw) / a0);
        a2 = static_cast<float>((1.0 - alpha) / a0);
    }

    void setPeaking(float freq, float q, float gainDb) {
        double A = std::pow(10.0, gainDb / 40.0);
        double w0 = TWO_PI * freq / SR;
        double cw = std::cos(w0), sw = std::sin(w0);
        double alpha = sw / (2.0 * q);
        double a0 = 1.0 + alpha / A;
        b0 = static_cast<float>((1.0 + alpha * A) / a0);
        b1 = static_cast<float>((-2.0 * cw) / a0);
        b2 = static_cast<float>((1.0 - alpha * A) / a0);
        a1 = b1;
        a2 = static_cast<float>((1.0 - alpha / A) / a0);
    }

    void setHighShelf(float freq, float q, float gainDb) {
        double A = std::pow(10.0, gainDb / 40.0);
        double w0 = TWO_PI * freq / SR;
        double cw = std::cos(w0), sw = std::sin(w0);
        double alpha = sw / (2.0 * q);
        double twoSqrtAAlpha = 2.0 * std::sqrt(A) * alpha;
        double a0 = (A + 1.0) - (A - 1.0) * cw + twoSqrtAAlpha;
        b0 = static_cast<float>((A * ((A + 1.0) + (A - 1.0) * cw + twoSqrtAAlpha)) / a0);
        b1 = static_cast<float>((-2.0 * A * ((A - 1.0) + (A + 1.0) * cw)) / a0);
        b2 = static_cast<float>((A * ((A + 1.0) + (A - 1.0) * cw - twoSqrtAAlpha)) / a0);
        a1 = static_cast<float>((2.0 * ((A - 1.0) - (A + 1.0) * cw)) / a0);
        a2 = static_cast<float>(((A + 1.0) - (A - 1.0) * cw - twoSqrtAAlpha) / a0);
    }

    void process(std::vector<float>& buf) {
        if (buf.empty()) return;
        float x1 = z1, x2 = z2;
        for (float& s : buf) {
            float y = b0 * s + x1;
            x1 = b1 * s - a1 * y + x2;
            x2 = b2 * s - a2 * y;
            s = y;
        }
        z1 = x1;
        z2 = x2;
    }
};

static void applyNaturalEq(std::vector<float>& pcm, const std::string& eqMode) {
    if (pcm.size() < 64) return;

    // 基礎淨化：切掉 <65Hz 底噪嗡鳴，柔化 >7800Hz 極端齒音尖刺，保留自然呼吸質感
    Biquad hp, deess;
    hp.setHighPass(65.0f, 0.707f);
    deess.setHighShelf(7800.0f, 0.707f, -1.5f);
    hp.process(pcm);
    deess.process(pcm);

    if (eqMode == "warm") {
        Biquad b1, b2;
        b1.setPeaking(330.0f, 1.0f, 1.6f);
        b2.setHighShelf(4500.0f, 0.707f, -1.0f);
        b1.process(pcm);
        b2.process(pcm);
    } else if (eqMode == "bright") {
        Biquad b1;
        b1.setPeaking(2600.0f, 0.8f, 1.8f);
        b1.process(pcm);
    } else if (eqMode == "deep") {
        Biquad b1, b2;
        b1.setPeaking(190.0f, 0.9f, 2.2f);
        b2.setHighShelf(4000.0f, 0.707f, -1.2f);
        b1.process(pcm);
        b2.process(pcm);
    } else if (eqMode == "soft") {
        Biquad b1;
        b1.setPeaking(3200.0f, 0.9f, -1.3f);
        b1.process(pcm);
    } else if (eqMode == "airy") {
        Biquad b1;
        b1.setHighShelf(4600.0f, 0.75f, 1.7f);
        b1.process(pcm);
    } else if (eqMode == "husky") {
        Biquad b1, b2;
        b1.setPeaking(230.0f, 0.9f, 1.7f);
        b2.setPeaking(2400.0f, 1.0f, 1.4f);
        b1.process(pcm);
        b2.process(pcm);
    }
}

static bool readFileBytes(const char* path, std::vector<uint8_t>& out) {
    FILE* f = std::fopen(path, "rb");
    if (!f) return false;
    std::fseek(f, 0, SEEK_END);
    long sz = std::ftell(f);
    if (sz <= 0) {
        std::fclose(f);
        return false;
    }
    std::rewind(f);
    out.resize(static_cast<size_t>(sz));
    size_t got = std::fread(out.data(), 1, static_cast<size_t>(sz), f);
    std::fclose(f);
    return got == static_cast<size_t>(sz);
}

static void freeModelWeights(Model& m) {
    auto freep = [](float*& p) {
        if (p) {
            std::free(p);
            p = nullptr;
        }
    };
    freep(m.e_ph); freep(m.e_tone); freep(m.e_brk); freep(m.e_prev);
    freep(m.dur_w); freep(m.dur_b);
    freep(m.p_in); freep(m.p_pos); freep(m.p_out); freep(m.p_b);
    freep(m.d_pos); freep(m.out); freep(m.out_b);
    freep(m.phase); freep(m.nmod);
    int nb = m.enc + m.pit + m.dec;
    if (nb > 32) nb = 32;
    for (int i = 0; i < nb; ++i) {
        freep(m.blk[i].dw); freep(m.blk[i].w1); freep(m.blk[i].w2);
        freep(m.blk[i].g);  freep(m.blk[i].b);  freep(m.blk[i].b1);
    }
    std::memset(&m, 0, sizeof(Model));
}

// ---- 全域單例引擎狀態（以 mutex 確保 TTS 服務 / HTTP 伺服器 / 試聽執行緒安全）----
struct EngineState {
    std::mutex mu;
    bool ready = false;

    Model ttsModel{};
    bool ttsLoaded = false;

    std::vector<uint8_t> g2pWasmBytes;
    IM3Environment m3Env = nullptr;
    IM3Runtime m3Rt = nullptr;
    IM3Module m3Mod = nullptr;
    IM3Function fnResetAll = nullptr;
    IM3Function fnReset = nullptr;
    IM3Function fnAlloc = nullptr;
    IM3Function fnG2pLoad = nullptr;
    IM3Function fnG2pConvert = nullptr;
    IM3Function fnG2pOutPtr = nullptr;

    void releaseG2p() {
        if (m3Rt) {
            m3_FreeRuntime(m3Rt);
            m3Rt = nullptr;
        }
        m3Mod = nullptr;
        if (m3Env) {
            m3_FreeEnvironment(m3Env);
            m3Env = nullptr;
        }
        fnResetAll = fnReset = fnAlloc = fnG2pLoad = fnG2pConvert = fnG2pOutPtr = nullptr;
        g2pWasmBytes.clear();
    }

    void releaseAll() {
        ready = false;
        releaseG2p();
        if (ttsLoaded) {
            freeModelWeights(ttsModel);
            ttsLoaded = false;
        }
    }

    bool initG2p(const char* wasmPath, const char* modelPath) {
        releaseG2p();
        std::vector<uint8_t> modelBytes;
        if (!readFileBytes(wasmPath, g2pWasmBytes)) {
            LOGE("無法讀取 g2p.wasm: %s", wasmPath);
            return false;
        }
        if (!readFileBytes(modelPath, modelBytes)) {
            LOGE("無法讀取 g2p.zg2u: %s", modelPath);
            return false;
        }

        m3Env = m3_NewEnvironment();
        if (!m3Env) return false;
        m3Rt = m3_NewRuntime(m3Env, 65536, nullptr);
        if (!m3Rt) {
            releaseG2p();
            return false;
        }

        IM3Module mod = nullptr;
        M3Result err = m3_ParseModule(m3Env, &mod, g2pWasmBytes.data(), static_cast<uint32_t>(g2pWasmBytes.size()));
        if (err) {
            LOGE("m3_ParseModule 失敗: %s", err);
            releaseG2p();
            return false;
        }
        err = m3_LoadModule(m3Rt, mod);
        if (err) {
            LOGE("m3_LoadModule 失敗: %s", err);
            m3_FreeModule(mod);
            releaseG2p();
            return false;
        }
        m3Mod = mod;

        if (m3_FindFunction(&fnResetAll,   m3Rt, "wasm_reset_all") ||
            m3_FindFunction(&fnReset,      m3Rt, "wasm_reset") ||
            m3_FindFunction(&fnAlloc,      m3Rt, "wasm_alloc") ||
            m3_FindFunction(&fnG2pLoad,    m3Rt, "g2p_load") ||
            m3_FindFunction(&fnG2pConvert, m3Rt, "g2p_convert") ||
            m3_FindFunction(&fnG2pOutPtr,  m3Rt, "g2p_out_ptr")) {
            LOGE("找不到 g2p.wasm 必要匯出函式");
            releaseG2p();
            return false;
        }

        if (m3_CallV(fnResetAll)) {
            LOGE("g2p wasm_reset_all 失敗");
            releaseG2p();
            return false;
        }

        uint32_t mSize = static_cast<uint32_t>(modelBytes.size());
        uint32_t ptr = 0;
        if (m3_CallV(fnAlloc, mSize) || m3_GetResultsV(fnAlloc, &ptr)) {
            LOGE("g2p wasm_alloc 失敗");
            releaseG2p();
            return false;
        }

        size_t memBytes = 0;
        uint8_t* mem = m3_GetMemory(m3Mod, &memBytes, 0);
        if (!mem || static_cast<uint64_t>(ptr) + mSize > static_cast<uint64_t>(memBytes)) {
            LOGE("g2p WASM 記憶體越界");
            releaseG2p();
            return false;
        }
        std::memcpy(mem + ptr, modelBytes.data(), mSize);

        uint32_t ok = 0;
        if (m3_CallV(fnG2pLoad, ptr, mSize) || m3_GetResultsV(fnG2pLoad, &ok) || !ok) {
            LOGE("g2p_load 失敗");
            releaseG2p();
            return false;
        }
        LOGI("芝麻 G2P WASM 引擎載入成功 (%u bytes)", mSize);
        return true;
    }

    bool init(const char* lvdPath, const char* g2pWasmPath, const char* g2pModelPath) {
        releaseAll();

        std::vector<uint8_t> lvdBytes;
        if (!readFileBytes(lvdPath, lvdBytes)) {
            LOGE("無法讀取 lvdou.lvd: %s", lvdPath);
            return false;
        }
        if (!load(ttsModel, lvdBytes.data(), static_cast<int>(lvdBytes.size()))) {
            LOGE("綠豆模型 lvdou.lvd 解析失敗");
            freeModelWeights(ttsModel);
            return false;
        }
        ttsLoaded = true;
        LOGI("綠豆 TTS 原生模型載入成功 (%zu bytes)", lvdBytes.size());

        if (!initG2p(g2pWasmPath, g2pModelPath)) {
            releaseAll();
            return false;
        }

        ready = true;
        return true;
    }

    std::string g2pConvertChunk(const std::string& chunk) {
        if (!m3Rt || !m3Mod || chunk.empty()) return "";
        if (m3_CallV(fnReset)) return "";

        uint32_t inLen = static_cast<uint32_t>(chunk.size() + 1);
        uint32_t ptr = 0;
        if (m3_CallV(fnAlloc, inLen) || m3_GetResultsV(fnAlloc, &ptr)) return "";

        size_t memBytes = 0;
        uint8_t* mem = m3_GetMemory(m3Mod, &memBytes, 0);
        if (!mem || static_cast<uint64_t>(ptr) + inLen > static_cast<uint64_t>(memBytes)) return "";
        std::memcpy(mem + ptr, chunk.c_str(), inLen);

        int32_t outLen = 0;
        if (m3_CallV(fnG2pConvert, ptr) || m3_GetResultsV(fnG2pConvert, &outLen) || outLen <= 0) {
            return "";
        }

        uint32_t outPtr = 0;
        if (m3_CallV(fnG2pOutPtr) || m3_GetResultsV(fnG2pOutPtr, &outPtr)) return "";

        mem = m3_GetMemory(m3Mod, &memBytes, 0);
        if (!mem || static_cast<uint64_t>(outPtr) + static_cast<uint32_t>(outLen) > static_cast<uint64_t>(memBytes)) {
            return "";
        }

        std::string res(reinterpret_cast<const char*>(mem + outPtr), static_cast<size_t>(outLen));
        // 檢查是否包含至少一個英文字母
        bool hasAlpha = false;
        for (char c : res) {
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')) {
                hasAlpha = true;
                break;
            }
        }
        return hasAlpha ? res : "";
    }

    std::string textToPinyin(const std::string& utf8) {
        if (!ready || utf8.empty()) return "";

        std::vector<std::string> chunks;
        std::string cur;
        size_t i = 0;
        while (i < utf8.size()) {
            unsigned char c = static_cast<unsigned char>(utf8[i]);
            if (c == '\n' || c == '\r') {
                if (!cur.empty()) {
                    chunks.push_back(cur);
                    cur.clear();
                }
                ++i;
                continue;
            }
            if (c == '!' || c == '?') {
                cur.push_back(static_cast<char>(c));
                chunks.push_back(cur);
                cur.clear();
                ++i;
                continue;
            }
            // UTF-8 中文標點：。 (E3 80 82) / ！ (EF BC 81) / ？ (EF BC 9F)
            if (i + 2 < utf8.size()) {
                unsigned char c1 = static_cast<unsigned char>(utf8[i + 1]);
                unsigned char c2 = static_cast<unsigned char>(utf8[i + 2]);
                bool isEnd =
                    (c == 0xE3 && c1 == 0x80 && c2 == 0x82) ||
                    (c == 0xEF && c1 == 0xBC && (c2 == 0x81 || c2 == 0x9F));
                if (isEnd) {
                    cur.append(utf8, i, 3);
                    chunks.push_back(cur);
                    cur.clear();
                    i += 3;
                    continue;
                }
            }
            cur.push_back(static_cast<char>(c));
            ++i;
        }
        if (!cur.empty()) chunks.push_back(cur);

        std::string out;
        for (const auto& ch : chunks) {
            std::string py = g2pConvertChunk(ch);
            if (!py.empty()) {
                if (!out.empty()) out += " _ ";
                out += py;
            }
        }
        return out;
    }

    std::vector<int16_t> synthesizePinyin(
        const std::string& pinyin,
        float pitchSemi,
        float tractVal,
        float rangeVal,
        float speedVal,
        float cordVal,
        float airVal,
        const std::string& eqMode,
        uint32_t seed
    ) {
        if (!ready || pinyin.empty()) return {};

        const float finalSpeed = std::clamp(speedVal, 0.55f, 1.80f);
        const float finalTract = std::clamp(tractVal, 0.65f, 1.35f);
        const float finalRange = std::clamp(rangeVal, 0.60f, 1.80f);
        const float finalCord  = std::clamp(cordVal,  0.50f, 1.40f);
        const float finalAir   = std::clamp(airVal,   0.10f, 2.50f);

        Arena A;
        Job J;
        if (!plan(ttsModel, J, A, pinyin.c_str())) {
            return {};
        }
        set_speed(J, finalSpeed);
        if (!pitch(ttsModel, J, A)) {
            return {};
        }

        // 調整音高 (pitch)、語調起伏 (range) 與聲道粗細 (tract)
        const int T = J.T;
        if (T <= 0) return {};

        double sumLf0 = 0.0;
        for (int t = 0; t < T; ++t) sumLf0 += J.lf0[t];
        const float meanLf0 = static_cast<float>(sumLf0 / T);
        const float pitchShift = pitchSemi * SEMI;

        for (int t = 0; t < T; ++t) {
            float v = meanLf0 + (J.lf0[t] - meanLf0) * finalRange + pitchShift;
            J.lf0[t] = std::clamp(v, LO_LF0, HI_LF0);
            J.tract[t] = finalTract;
        }

        const uint32_t safeSeed = (seed == 0) ? 0x9E3779B9u : seed;
        if (!render(ttsModel, J, A, nullptr, safeSeed)) {
            return {};
        }

        const int n = J.T * HOP;
        if (n <= 0) return {};

        std::vector<float> y(static_cast<size_t>(n));
        for (int i = 0; i < n; ++i) {
            y[i] = J.h[i] * finalCord + J.n[i] * finalAir;
        }

        // 自然 EQ 塑形 + 底噪去除 + 齒音柔化
        applyNaturalEq(y, eqMode);

        // 活動幀 RMS 響度統一（與朋友範例一致，避免不同音色音量落差過大）
        const int nFrames = n / HOP;
        float rms = 0.0f;
        if (nFrames > 0) {
            std::vector<float> lv(static_cast<size_t>(nFrames));
            float maxLv = 0.0f;
            for (int f = 0; f < nFrames; ++f) {
                const float* base = y.data() + f * HOP;
                double acc = 0.0;
                for (int k = 0; k < HOP; ++k) acc += base[k] * base[k];
                float v = static_cast<float>(acc / HOP);
                lv[f] = v;
                if (v > maxLv) maxLv = v;
            }
            const float thresh = maxLv * 0.01f;
            double activeSum = 0.0;
            int activeCnt = 0;
            for (float v : lv) {
                if (v > thresh) {
                    activeSum += v;
                    ++activeCnt;
                }
            }
            rms = (activeCnt > 0) ? static_cast<float>(std::sqrt(activeSum / activeCnt)) : 0.0f;
        } else {
            double acc = 0.0;
            for (float s : y) acc += s * s;
            rms = static_cast<float>(std::sqrt(acc / n));
        }

        const float quiet = 0.6f + 0.4f * std::min(1.0f, finalCord);
        const float gain = (rms > 1e-5f) ? (0.17f * quiet / rms) : 0.0f;

        std::vector<int16_t> pcm16(static_cast<size_t>(n));
        for (int i = 0; i < n; ++i) {
            float sample = std::tanh(y[i] * gain);
            if (!std::isfinite(sample)) sample = 0.0f;
            sample = std::clamp(sample, -0.99f, 0.99f);
            pcm16[i] = static_cast<int16_t>(std::lrintf(sample * 32767.0f));
        }
        return pcm16;
    }
};

static EngineState gEngine;

static std::string jstrToStd(JNIEnv* env, jstring js) {
    if (!js) return "";
    const char* p = env->GetStringUTFChars(js, nullptr);
    if (!p) return "";
    std::string s(p);
    env->ReleaseStringUTFChars(js, p);
    return s;
}

static jshortArray toJShortArray(JNIEnv* env, const std::vector<int16_t>& pcm) {
    jshortArray arr = env->NewShortArray(static_cast<jsize>(pcm.size()));
    if (!arr) return nullptr;
    if (!pcm.empty()) {
        env->SetShortArrayRegion(arr, 0, static_cast<jsize>(pcm.size()),
                                 reinterpret_cast<const jshort*>(pcm.data()));
    }
    return arr;
}

} // namespace lvdou_jni

extern "C" JNIEXPORT jboolean JNICALL
Java_com_lvdoutts_app_NativeTtsEngine_nativeInit(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring lvdPath,
    jstring g2pWasmPath,
    jstring g2pModelPath
) {
    std::lock_guard<std::mutex> lock(lvdou_jni::gEngine.mu);
    std::string lvd = lvdou_jni::jstrToStd(env, lvdPath);
    std::string wasm = lvdou_jni::jstrToStd(env, g2pWasmPath);
    std::string g2p = lvdou_jni::jstrToStd(env, g2pModelPath);
    return lvdou_jni::gEngine.init(lvd.c_str(), wasm.c_str(), g2p.c_str()) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_lvdoutts_app_NativeTtsEngine_nativeRelease(
    JNIEnv* /*env*/,
    jobject /*thiz*/
) {
    std::lock_guard<std::mutex> lock(lvdou_jni::gEngine.mu);
    lvdou_jni::gEngine.releaseAll();
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_lvdoutts_app_NativeTtsEngine_nativeTextToPinyin(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring text
) {
    std::lock_guard<std::mutex> lock(lvdou_jni::gEngine.mu);
    std::string s = lvdou_jni::jstrToStd(env, text);
    std::string py = lvdou_jni::gEngine.textToPinyin(s);
    return env->NewStringUTF(py.c_str());
}

extern "C" JNIEXPORT jshortArray JNICALL
Java_com_lvdoutts_app_NativeTtsEngine_nativeSynthesizePinyin(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring pinyin,
    jfloat pitch,
    jfloat tract,
    jfloat range,
    jfloat speed,
    jfloat cord,
    jfloat air,
    jstring eqMode,
    jint seed
) {
    std::lock_guard<std::mutex> lock(lvdou_jni::gEngine.mu);
    std::string py = lvdou_jni::jstrToStd(env, pinyin);
    std::string eq = lvdou_jni::jstrToStd(env, eqMode);
    auto pcm = lvdou_jni::gEngine.synthesizePinyin(
        py, pitch, tract, range, speed, cord, air, eq, static_cast<uint32_t>(seed)
    );
    return lvdou_jni::toJShortArray(env, pcm);
}

extern "C" JNIEXPORT jshortArray JNICALL
Java_com_lvdoutts_app_NativeTtsEngine_nativeSynthesizeText(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring text,
    jfloat pitch,
    jfloat tract,
    jfloat range,
    jfloat speed,
    jfloat cord,
    jfloat air,
    jstring eqMode,
    jint seed
) {
    std::lock_guard<std::mutex> lock(lvdou_jni::gEngine.mu);
    std::string s = lvdou_jni::jstrToStd(env, text);
    std::string py = lvdou_jni::gEngine.textToPinyin(s);
    if (py.empty()) return lvdou_jni::toJShortArray(env, {});
    std::string eq = lvdou_jni::jstrToStd(env, eqMode);
    auto pcm = lvdou_jni::gEngine.synthesizePinyin(
        py, pitch, tract, range, speed, cord, air, eq, static_cast<uint32_t>(seed)
    );
    return lvdou_jni::toJShortArray(env, pcm);
}
