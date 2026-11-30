// Ghost-Music piyano sampler'ı.
// render() gerçek zamanlı ses iş parçacığında çalışır: kilit yok, bellek ayırma yok, dosya/çözme yok.
#pragma once

#include <atomic>
#include <cstdint>
#include <memory>

#include "Params.h"
#include "SampleBank.h"
#include "SpscQueue.h"
#include "Streamer.h"
#include "StringSynth.h"

namespace ghost {

constexpr int kNumFingers = 10;
constexpr int kVoicePool = 40;      // fiziksel ses yuvası (32 mantıksal sınır + hızlı sönen çalınmış sesler için yedek)

// Pluck: finger = tel kimliği, paramValue = frekans (Hz), vel = genlik 0..127, paramId = pan (-100..100)
// Damp: finger = tel kimliği (255 = tüm teller)
enum class EventType : uint8_t { NoteOn = 1, NoteOff = 2, AllOff = 3, SetParam = 4, Pluck = 5, Damp = 6 };

struct Event {
    EventType type = EventType::NoteOn;
    uint8_t finger = 0;
    uint8_t midi = 0;
    uint8_t vel = 0;
    int32_t paramId = 0;
    float paramValue = 0.0f;
    int64_t captureNs = 0;  // kameranın kare zaman damgası (CLOCK_MONOTONIC tabanı)
    int64_t frameId = 0;    // aynı kamera karesinden gelen olaylar aynı frameId'yi taşır
};

// İstatistikler: ses iş parçacığı yazar, diğer iş parçacıkları okur (yalnızca atomikler).
struct EngineStats {
    std::atomic<uint64_t> framesRendered{0};
    std::atomic<uint64_t> callbacks{0};
    std::atomic<uint64_t> noteOns{0};
    std::atomic<uint64_t> noteOffs{0};
    std::atomic<uint64_t> starvations{0};      // tail verisi zamanında gelmedi
    std::atomic<uint64_t> stolenVoices{0};
    std::atomic<uint64_t> heldVoicesStolen{0};  // her zaman 0 olmalı
    std::atomic<uint64_t> droppedEvents{0};     // kuyruk doluydu
    std::atomic<uint64_t> missingSamples{0};    // aralık dışı nota
    std::atomic<int> activeVoices{0};
    std::atomic<int> peakVoices{0};
    std::atomic<int> heldVoices{0};
    std::atomic<int> effectiveMaxVoices{32};
    std::atomic<float> loadEma{0.0f};           // render süresi / blok süresi
    std::atomic<float> loadMax{0.0f};
    std::atomic<uint64_t> overloadBlocks{0};    // yük > 1.0 olan bloklar
    std::atomic<uint64_t> plucks{0};
    std::atomic<int> activeStrings{0};
};

// Son nota başlangıçları (gecikme ölçümü için): ses iş parçacığı yazar.
struct OnsetRecord {
    std::atomic<int64_t> captureNs{0};
    std::atomic<int64_t> startFrame{0};
    std::atomic<int64_t> frameId{0};
    std::atomic<uint32_t> seq{0};
};
constexpr int kOnsetRing = 256;

struct Voice;

class SamplerEngine {
public:
    explicit SamplerEngine(const SampleBank& bank);
    ~SamplerEngine();

    void setOutputSampleRate(int sr);
    int outputSampleRate() const { return outRate_; }

    // Üretici tarafı (ses iş parçacığı dışı). Aynı anda tek üretici olmalı (Kotlin tarafı kilitle sağlar).
    bool post(const Event& e);

    // Ses iş parçacığı: stereo interleaved float.
    void render(float* out, int frames);

    Streamer& streamer() { return *streamer_; }
    StringSynth& strings() { return strings_; }
    const EngineStats& stats() const { return stats_; }
    const OnsetRecord& onset(int i) const { return onsets_[i % kOnsetRing]; }
    uint32_t onsetWriteIndex() const { return onsetWrite_.load(std::memory_order_acquire); }
    int64_t framePosition() const { return framePos_.load(std::memory_order_acquire); }
    // Aynı kamera karesindeki notaların motorun eklediği başlangıç farkı (kare cinsinden), son N grup.
    int64_t maxSameFrameSpread() const { return maxSpread_.load(std::memory_order_relaxed); }
    float param(ParamId id) const { return params_.get(id); }

private:
    void handle(const Event& e);
    void noteOn(int finger, int midi, int vel, const Event& e);
    void noteOff(int finger);
    int allocateVoice();
    void startRelease(Voice& v);
    void startKill(Voice& v, float ms, int curve);
    void releaseNoise(int midi, int vel, double heldSec);
    float releaseMsFor(int midi) const;
    float restrikeMsFor(int midi, int vel) const;
    void renderVoice(Voice& v, int vi, float* out, int frames);
    void adaptLoad(float load);

    const SampleBank& bank_;
    std::unique_ptr<Streamer> streamer_;
    std::unique_ptr<Voice[]> voices_;
    int fingerVoice_[kNumFingers];
    SpscQueue<Event, 512> queue_;
    EngineParams params_;
    int outRate_ = 48000;
    double rateRatio_ = 1.0;
    std::atomic<int64_t> framePos_{0};
    EngineStats stats_;
    OnsetRecord onsets_[kOnsetRing];
    std::atomic<uint32_t> onsetWrite_{0};
    // aynı-kare başlangıç farkı izleme
    int64_t lastFrameId_ = -1;
    int64_t lastFrameMinStart_ = 0;
    std::atomic<int64_t> maxSpread_{0};
    uint64_t serial_ = 0;
    float loadEma_ = 0.0f;
    int highLoadBlocks_ = 0;
    int lowLoadBlocks_ = 0;
    int effMax_ = 32;
    bool cheapInterp_ = false;
    StringSynth strings_;
};

}  // namespace ghost
