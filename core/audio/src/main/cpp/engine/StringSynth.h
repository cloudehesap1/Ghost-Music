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
    float prev = 0.0f;        // iki noktalı ortalama filtresi durumu
    float dcX = 0.0f, dcY = 0.0f;
    float gainL = 0.5f, gainR = 0.5f;
    float dampPos = 0.0f, dampLen = 1.0f;
    float peak = 0.0f;
    int peakCount = 0;
    uint64_t serial = 0;
};

class StringSynth {
public:
    StringSynth();
    void setSampleRate(int sr) { sr_ = sr > 0 ? sr : 48000; }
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
    StringVoice voices_[kStringVoices];
    int sr_ = 48000;
    uint32_t rng_ = 0x12345678u;
    uint64_t serial_ = 0;
    float scratch_[kStringDelay];  // uyarım üretimi için (ses iş parçacığında yığın kullanmamak için)
};

}  // namespace ghost
