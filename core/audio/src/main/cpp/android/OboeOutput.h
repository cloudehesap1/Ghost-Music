#pragma once
#include <oboe/Oboe.h>

#include <atomic>
#include <memory>
#include <mutex>

#include "../engine/SamplerEngine.h"

namespace ghost {

// Oboe çıkış akışı. Veri geri çağrısı yalnızca SamplerEngine::render'ı çağırır.
class OboeOutput : public oboe::AudioStreamDataCallback, public oboe::AudioStreamErrorCallback {
public:
    explicit OboeOutput(SamplerEngine& engine) : engine_(engine) {}
    ~OboeOutput() override { close(); }

    bool open();
    void close();
    bool start();
    void stop();

    oboe::DataCallbackResult onAudioReady(oboe::AudioStream* stream, void* audioData, int32_t numFrames) override;
    void onErrorAfterClose(oboe::AudioStream* stream, oboe::Result error) override;

    // Ses iş parçacığı DIŞINDAN çağrılır.
    void tuneBuffer();              // xrun artarsa tampon bir burst büyütülür
    int32_t xruns();
    int32_t bufferSize();
    int32_t burst();
    int32_t sampleRate();
    double outputLatencyMs();
    // Motorun mutlak kare konumu -> CLOCK_MONOTONIC sunum zamanı (ns). Başarısızsa false.
    bool presentationTimeNs(int64_t engineFrame, int64_t& outNs);
    int reopenCount() const { return reopens_.load(); }

private:
    bool openLocked();
    SamplerEngine& engine_;
    std::mutex lock_;
    std::shared_ptr<oboe::AudioStream> stream_;
    std::atomic<int64_t> frameBase_{0};  // akış açıldığında motorun kare konumu
    std::atomic<bool> started_{false};
    std::atomic<int> reopens_{0};
    int32_t lastXruns_ = 0;
};

}  // namespace ghost
