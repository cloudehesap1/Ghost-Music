// Telli çalgı sentezi (genişletilmiş Karplus-Strong). Hava gitarı için.
// Kayıt değil fiziksel modeldir: perde, telin ekrandaki uzunluğundan sürekli olarak türetilebilir.
// render() ses iş parçacığında çalışır: bellek ayırmaz, kilit almaz.
#pragma once

#include <cstdint>

namespace ghost {

constexpr int kStringVoices = 12;
constexpr int kStringDelay = 4096;  // ≥ 48000/27.5 Hz

struct StringVoice {
    bool active = false;
    bool damping = false;
    int stringId = -1;
    float buf[kStringDelay];
    int w = 0;
    float delay = 100.0f;     // okuma gecikmesi (örnek)
    float loopGain = 0.996f;  // döngü başına kayıp
    float prev = 0.0f;        // döngü alçak geçiren filtresi durumu
    float rho = 0.35f;        // döngü filtresi: y = (1-rho)·x + rho·x[-1] (küçük = parlak, çelik tel)
    int click = 0;            // pena tıkırtısı kalan örnek
    float clickAmp = 0.0f;
    float clickLp = 0.0f;
    float dcX = 0.0f, dcY = 0.0f;
    float gainL = 0.5f, gainR = 0.5f;
    float dampPos = 0.0f, dampLen = 1.0f;
    float peak = 0.0f;
    int peakCount = 0;
    uint64_t serial = 0;
};

/** RBJ bant geçiren (sabit 0 dB tepe) — gitar gövdesi rezonansları için. */
struct Biquad {
    float b0 = 0, b1 = 0, b2 = 0, a1 = 0, a2 = 0;
    float x1 = 0, x2 = 0, y1 = 0, y2 = 0;
    void bandpass(float sr, float f, float q);
    inline float process(float x) {
        const float y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2;
        x2 = x1; x1 = x; y2 = y1; y1 = y;
        return y;
    }
};

class StringSynth {
public:
    StringSynth();
    void setSampleRate(int sr);
    // freqHz: 27.5..1500, amp: 0..1, pan: -1..1
    void pluck(int stringId, float freqHz, float amp, float pan);
    // Aynı teli susturur (yeniden çekmeden önce veya tel silinince)
    void damp(int stringId, float ms);
    void dampAll(float ms);
    void render(float* out, int frames);
    int active() const;
    // Testler için: o anki ses çıkışı tepe değeri izleme
    float decaySecondsFor(float freqHz) const;

private:
    float rnd();
    void renderChunk(float* out, int frames);
    StringVoice voices_[kStringVoices];
    int sr_ = 48000;
    uint32_t rng_ = 0x12345678u;
    uint64_t serial_ = 0;
    float scratch_[kStringDelay];  // uyarım üretimi için (ses iş parçacığında yığın kullanmamak için)
    static constexpr int kBodyModes = 4;
    static constexpr int kChunk = 256;
    Biquad bodyL_[kBodyModes], bodyR_[kBodyModes];
    float bodyGain_[kBodyModes] = {1.0f, 0.75f, 0.45f, 0.22f};
    float bus_[kChunk * 2];
};

}  // namespace ghost
