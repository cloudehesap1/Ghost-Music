// Motor parametreleri. Hepsi çalışma sırasında SetParam olayıyla değiştirilebilir
// (tekrar vuruş sönümü dahil — sabit kodlanmış değer yoktur).
#pragma once

namespace ghost {

enum class ParamId : int {
    MasterGainDb = 0,
    RestrikeFadeMs = 1,       // aynı parmak + aynı nota tekrar vuruşunda eski kuyruğun sönme süresi
    RestrikeCurve = 2,        // 0 = doğrusal, 1 = eşit güç (kosinüs), 2 = üstel (-60 dB)
    RestrikeMode = 3,         // 0 = eski kuyruğu söndür, 1 = eski kuyruk çalmaya devam etsin
    RestrikeScaleLowPitch = 4,   // C2 için süre çarpanı
    RestrikeScaleHighPitch = 5,  // C7 için süre çarpanı (arası doğrusal)
    RestrikeScaleSoft = 6,       // hız 1 için süre çarpanı
    RestrikeScaleHard = 7,       // hız 127 için süre çarpanı
    ReleaseMsLowPitch = 8,    // parmak açılınca susturucu sönümü (-60 dB'ye kadar), C2
    ReleaseMsHighPitch = 9,   // aynı, C7
    ReleaseNoiseDb = 10,      // tuş bırakma sesi seviyesi (Salamander SFZ: -37 dB)
    ReleaseNoiseVeltrack = 11,  // 0..1 (Salamander SFZ: 0.82)
    MaxVoices = 12,           // mantıksal ses sınırı (basılı sesler hiçbir zaman çalınmaz)
    LoadHigh = 13,            // ses iş parçacığı yükü bu oranı aşarsa kuyruk sayısı azaltılır
    LoadLow = 14,
    Count = 15
};

struct EngineParams {
    float masterGainDb = -9.0f;
    float restrikeFadeMs = 30.0f;
    int restrikeCurve = 1;
    int restrikeMode = 0;
    float restrikeScaleLowPitch = 1.0f;
    float restrikeScaleHighPitch = 1.0f;
    float restrikeScaleSoft = 1.0f;
    float restrikeScaleHard = 1.0f;
    float releaseMsLowPitch = 900.0f;
    float releaseMsHighPitch = 450.0f;
    float releaseNoiseDb = -37.0f;
    float releaseNoiseVeltrack = 0.82f;
    int maxVoices = 32;
    float loadHigh = 0.70f;
    float loadLow = 0.50f;

    void set(ParamId id, float v);
    float get(ParamId id) const;
};

inline void EngineParams::set(ParamId id, float v) {
    switch (id) {
        case ParamId::MasterGainDb: masterGainDb = v; break;
        case ParamId::RestrikeFadeMs: restrikeFadeMs = v < 1.0f ? 1.0f : (v > 2000.0f ? 2000.0f : v); break;
        case ParamId::RestrikeCurve: restrikeCurve = static_cast<int>(v); break;
        case ParamId::RestrikeMode: restrikeMode = static_cast<int>(v); break;
        case ParamId::RestrikeScaleLowPitch: restrikeScaleLowPitch = v; break;
        case ParamId::RestrikeScaleHighPitch: restrikeScaleHighPitch = v; break;
        case ParamId::RestrikeScaleSoft: restrikeScaleSoft = v; break;
        case ParamId::RestrikeScaleHard: restrikeScaleHard = v; break;
        case ParamId::ReleaseMsLowPitch: releaseMsLowPitch = v < 5.0f ? 5.0f : v; break;
        case ParamId::ReleaseMsHighPitch: releaseMsHighPitch = v < 5.0f ? 5.0f : v; break;
        case ParamId::ReleaseNoiseDb: releaseNoiseDb = v; break;
        case ParamId::ReleaseNoiseVeltrack: releaseNoiseVeltrack = v; break;
        case ParamId::MaxVoices: maxVoices = static_cast<int>(v); break;
        case ParamId::LoadHigh: loadHigh = v; break;
        case ParamId::LoadLow: loadLow = v; break;
        default: break;
    }
}

inline float EngineParams::get(ParamId id) const {
    switch (id) {
        case ParamId::MasterGainDb: return masterGainDb;
        case ParamId::RestrikeFadeMs: return restrikeFadeMs;
        case ParamId::RestrikeCurve: return static_cast<float>(restrikeCurve);
        case ParamId::RestrikeMode: return static_cast<float>(restrikeMode);
        case ParamId::RestrikeScaleLowPitch: return restrikeScaleLowPitch;
        case ParamId::RestrikeScaleHighPitch: return restrikeScaleHighPitch;
        case ParamId::RestrikeScaleSoft: return restrikeScaleSoft;
        case ParamId::RestrikeScaleHard: return restrikeScaleHard;
        case ParamId::ReleaseMsLowPitch: return releaseMsLowPitch;
        case ParamId::ReleaseMsHighPitch: return releaseMsHighPitch;
        case ParamId::ReleaseNoiseDb: return releaseNoiseDb;
        case ParamId::ReleaseNoiseVeltrack: return releaseNoiseVeltrack;
        case ParamId::MaxVoices: return static_cast<float>(maxVoices);
        case ParamId::LoadHigh: return loadHigh;
        case ParamId::LoadLow: return loadLow;
        default: return 0.0f;
    }
}

}  // namespace ghost
