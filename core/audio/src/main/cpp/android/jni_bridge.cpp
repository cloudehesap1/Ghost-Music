// Kotlin <-> C++ köprüsü. Bu fonksiyonların hiçbiri ses iş parçacığında çalışmaz.
#include <android/asset_manager_jni.h>
#include <android/log.h>
#include <jni.h>

#include <algorithm>
#include <memory>
#include <mutex>
#include <string>

#include "../engine/SampleBank.h"
#include "../engine/SamplerEngine.h"
#include "AndroidAssets.h"
#include "OboeOutput.h"

using namespace ghost;

namespace {
struct Native {
    jobject assetManagerRef = nullptr;  // AAssetManager'ın yaşamasını garanti eder
    std::unique_ptr<AndroidAssets> assets;
    SampleBank bank;
    std::unique_ptr<SamplerEngine> engine;
    std::unique_ptr<OboeOutput> out;
    std::mutex postLock;  // tek üretici kuralı (SPSC kuyruk)
    std::string error;
};

Native* N(jlong h) { return reinterpret_cast<Native*>(h); }
}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL Java_com_ghostmusic_audio_NativeBridge_nativeCreate(JNIEnv*, jclass) {
    return reinterpret_cast<jlong>(new Native());
}

JNIEXPORT jboolean JNICALL Java_com_ghostmusic_audio_NativeBridge_nativeLoad(JNIEnv* env, jclass, jlong h, jobject am,
                                                                            jstring jdir) {
    Native* n = N(h);
    n->assetManagerRef = env->NewGlobalRef(am);
    AAssetManager* mgr = AAssetManager_fromJava(env, am);
    n->assets.reset(new AndroidAssets(mgr));
    const char* d = env->GetStringUTFChars(jdir, nullptr);
    const std::string dir(d);
    env->ReleaseStringUTFChars(jdir, d);
    if (!n->bank.load(*n->assets, dir)) {
        n->error = n->bank.error();
        __android_log_print(ANDROID_LOG_ERROR, "GhostAudio", "yükleme hatası: %s", n->error.c_str());
        return JNI_FALSE;
    }
    n->engine.reset(new SamplerEngine(n->bank));
    n->engine->streamer().start();
    n->out.reset(new OboeOutput(*n->engine));
    return JNI_TRUE;
}

JNIEXPORT jstring JNICALL Java_com_ghostmusic_audio_NativeBridge_nativeError(JNIEnv* env, jclass, jlong h) {
    return env->NewStringUTF(N(h)->error.c_str());
}

JNIEXPORT jboolean JNICALL Java_com_ghostmusic_audio_NativeBridge_nativeStart(JNIEnv*, jclass, jlong h) {
    Native* n = N(h);
    if (!n->out) return JNI_FALSE;
    return n->out->start() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL Java_com_ghostmusic_audio_NativeBridge_nativeStop(JNIEnv*, jclass, jlong h) {
    Native* n = N(h);
    if (n->out) n->out->close();
}

JNIEXPORT jboolean JNICALL Java_com_ghostmusic_audio_NativeBridge_nativeNoteOn(JNIEnv*, jclass, jlong h, jint finger,
                                                                              jint midi, jint vel, jlong captureNs,
                                                                              jlong frameId) {
    Native* n = N(h);
    if (!n->engine) return JNI_FALSE;
    Event e;
    e.type = EventType::NoteOn;
    e.finger = static_cast<uint8_t>(finger);
    e.midi = static_cast<uint8_t>(midi);
    e.vel = static_cast<uint8_t>(vel);
    e.captureNs = captureNs;
    e.frameId = frameId;
    std::lock_guard<std::mutex> g(n->postLock);
    return n->engine->post(e) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL Java_com_ghostmusic_audio_NativeBridge_nativeNoteOff(JNIEnv*, jclass, jlong h, jint finger,
                                                                               jlong captureNs, jlong frameId) {
    Native* n = N(h);
    if (!n->engine) return JNI_FALSE;
    Event e;
    e.type = EventType::NoteOff;
    e.finger = static_cast<uint8_t>(finger);
    e.captureNs = captureNs;
    e.frameId = frameId;
    std::lock_guard<std::mutex> g(n->postLock);
    return n->engine->post(e) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL Java_com_ghostmusic_audio_NativeBridge_nativePluck(JNIEnv*, jclass, jlong h, jint stringId,
                                                                             jfloat hz, jint amp, jint pan) {
    Native* n = N(h);
    if (!n->engine) return JNI_FALSE;
    Event e;
    e.type = EventType::Pluck;
    e.finger = static_cast<uint8_t>(stringId);
    e.paramValue = hz;
    e.vel = static_cast<uint8_t>(amp);
    e.paramId = pan;
    std::lock_guard<std::mutex> g(n->postLock);
    return n->engine->post(e) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL Java_com_ghostmusic_audio_NativeBridge_nativeDamp(JNIEnv*, jclass, jlong h, jint stringId) {
    Native* n = N(h);
    if (!n->engine) return;
    Event e;
    e.type = EventType::Damp;
    e.finger = static_cast<uint8_t>(stringId);
    std::lock_guard<std::mutex> g(n->postLock);
    n->engine->post(e);
}

JNIEXPORT void JNICALL Java_com_ghostmusic_audio_NativeBridge_nativeAllOff(JNIEnv*, jclass, jlong h) {
    Native* n = N(h);
    if (!n->engine) return;
    Event e;
    e.type = EventType::AllOff;
    std::lock_guard<std::mutex> g(n->postLock);
    n->engine->post(e);
}

JNIEXPORT void JNICALL Java_com_ghostmusic_audio_NativeBridge_nativeSetParam(JNIEnv*, jclass, jlong h, jint id,
                                                                            jfloat value) {
    Native* n = N(h);
    if (!n->engine) return;
    Event e;
    e.type = EventType::SetParam;
    e.paramId = id;
    e.paramValue = value;
    std::lock_guard<std::mutex> g(n->postLock);
    n->engine->post(e);
}

// Sabit düzen — Kotlin tarafındaki AudioStats ile eşleşir.
JNIEXPORT void JNICALL Java_com_ghostmusic_audio_NativeBridge_nativeStats(JNIEnv* env, jclass, jlong h, jlongArray arr) {
    Native* n = N(h);
    jlong v[26] = {0};
    if (n->engine) {
        const EngineStats& s = n->engine->stats();
        v[0] = static_cast<jlong>(s.framesRendered.load());
        v[1] = static_cast<jlong>(s.callbacks.load());
        v[2] = static_cast<jlong>(s.noteOns.load());
        v[3] = static_cast<jlong>(s.noteOffs.load());
        v[4] = static_cast<jlong>(s.starvations.load());
        v[5] = static_cast<jlong>(s.stolenVoices.load());
        v[6] = static_cast<jlong>(s.heldVoicesStolen.load());
        v[7] = static_cast<jlong>(s.droppedEvents.load());
        v[8] = static_cast<jlong>(s.missingSamples.load());
        v[9] = s.activeVoices.load();
        v[10] = s.peakVoices.load();
        v[11] = s.heldVoices.load();
        v[12] = s.effectiveMaxVoices.load();
        v[13] = static_cast<jlong>(s.loadEma.load() * 1e6);
        v[14] = static_cast<jlong>(s.loadMax.load() * 1e6);
        v[15] = static_cast<jlong>(s.overloadBlocks.load());
        v[21] = n->engine->maxSameFrameSpread();
        v[23] = static_cast<jlong>(n->engine->streamer().decodeErrors());
        v[24] = static_cast<jlong>(n->bank.headBytes());
        v[25] = n->engine->outputSampleRate();
    }
    if (n->out) {
        n->out->tuneBuffer();
        v[16] = n->out->xruns();
        v[17] = n->out->bufferSize();
        v[18] = n->out->burst();
        v[19] = n->out->sampleRate();
        v[20] = static_cast<jlong>(n->out->outputLatencyMs() * 1000.0);
        v[22] = n->out->reopenCount();
    }
    const jsize len = std::min<jsize>(26, env->GetArrayLength(arr));
    env->SetLongArrayRegion(arr, 0, len, v);
}

// Yeni nota başlangıçları: (seq, captureNs, presentationNs, frameId) dörtlüleri. Dönüş: yazılan kayıt sayısı.
JNIEXPORT jint JNICALL Java_com_ghostmusic_audio_NativeBridge_nativeOnsets(JNIEnv* env, jclass, jlong h, jint sinceSeq,
                                                                          jlongArray arr) {
    Native* n = N(h);
    if (!n->engine || !n->out) return 0;
    const jsize cap = env->GetArrayLength(arr) / 4;
    const uint32_t w = n->engine->onsetWriteIndex();
    uint32_t from = static_cast<uint32_t>(sinceSeq);
    if (w - from > static_cast<uint32_t>(kOnsetRing)) from = w - kOnsetRing;
    jsize count = 0;
    jlong buf[4 * 64];
    for (uint32_t s = from; s < w && count < cap && count < 64; ++s) {
        const OnsetRecord& r = n->engine->onset(static_cast<int>(s));
        if (r.seq.load(std::memory_order_acquire) != s + 1) continue;
        int64_t pres = 0;
        if (!n->out->presentationTimeNs(r.startFrame.load(), pres)) pres = 0;
        buf[count * 4 + 0] = s + 1;
        buf[count * 4 + 1] = r.captureNs.load();
        buf[count * 4 + 2] = pres;
        buf[count * 4 + 3] = r.frameId.load();
        ++count;
    }
    if (count > 0) env->SetLongArrayRegion(arr, 0, count * 4, buf);
    return count;
}

JNIEXPORT void JNICALL Java_com_ghostmusic_audio_NativeBridge_nativeDestroy(JNIEnv* env, jclass, jlong h) {
    Native* n = N(h);
    if (n->out) n->out->close();
    n->out.reset();
    n->engine.reset();
    n->assets.reset();
    if (n->assetManagerRef) env->DeleteGlobalRef(n->assetManagerRef);
    delete n;
}

}  // extern "C"
