#include "OboeOutput.h"

#include <android/log.h>
#include <time.h>

#include <thread>

#define LOG_TAG "GhostAudio"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)

namespace ghost {

bool OboeOutput::openLocked() {
    oboe::AudioStreamBuilder b;
    b.setDirection(oboe::Direction::Output)
        ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
        ->setSharingMode(oboe::SharingMode::Exclusive)
        ->setFormat(oboe::AudioFormat::Float)
        ->setChannelCount(oboe::ChannelCount::Stereo)
        ->setUsage(oboe::Usage::Game)
        ->setContentType(oboe::ContentType::Music)
        ->setFormatConversionAllowed(true)
        ->setChannelConversionAllowed(true)
        ->setDataCallback(this)
        ->setErrorCallback(this);
    const oboe::Result r = b.openStream(stream_);
    if (r != oboe::Result::OK || !stream_) {
        LOGW("openStream başarısız: %s", oboe::convertToText(r));
        stream_.reset();
        return false;
    }
    engine_.setOutputSampleRate(stream_->getSampleRate());
    const int32_t burst = stream_->getFramesPerBurst();
    stream_->setBufferSizeInFrames(burst * 2);
    auto xr = stream_->getXRunCount();
    lastXruns_ = xr ? xr.value() : 0;
    LOGI("akış açıldı: %d Hz, burst %d, tampon %d, paylaşım %s, mod %s", stream_->getSampleRate(), burst,
         stream_->getBufferSizeInFrames(),
         stream_->getSharingMode() == oboe::SharingMode::Exclusive ? "exclusive" : "shared",
         stream_->getPerformanceMode() == oboe::PerformanceMode::LowLatency ? "low-latency" : "diğer");
    return true;
}

bool OboeOutput::open() {
    std::lock_guard<std::mutex> g(lock_);
    if (stream_) return true;
    return openLocked();
}

bool OboeOutput::start() {
    std::lock_guard<std::mutex> g(lock_);
    if (!stream_ && !openLocked()) return false;
    frameBase_.store(engine_.framePosition());
    const oboe::Result r = stream_->requestStart();
    started_.store(r == oboe::Result::OK);
    return r == oboe::Result::OK;
}

void OboeOutput::stop() {
    std::lock_guard<std::mutex> g(lock_);
    started_.store(false);
    if (stream_) stream_->requestStop();
}

void OboeOutput::close() {
    std::lock_guard<std::mutex> g(lock_);
    started_.store(false);
    if (stream_) {
        stream_->stop();
        stream_->close();
        stream_.reset();
    }
}

oboe::DataCallbackResult OboeOutput::onAudioReady(oboe::AudioStream* stream, void* audioData, int32_t numFrames) {
    float* out = static_cast<float*>(audioData);
    if (stream->getChannelCount() == 2) {
        engine_.render(out, numFrames);
    } else {
        // Beklenmedik kanal sayısı: sessizlik (motor stereo üretir).
        const int n = numFrames * stream->getChannelCount();
        for (int i = 0; i < n; ++i) out[i] = 0.0f;
    }
    return oboe::DataCallbackResult::Continue;
}

void OboeOutput::onErrorAfterClose(oboe::AudioStream* stream, oboe::Result error) {
    // Kulaklık takılıp çıkarıldığında vb. akış kapanır: yeniden aç ve başlat.
    LOGW("akış kapandı: %s, yeniden açılıyor", oboe::convertToText(error));
    reopens_.fetch_add(1);
    std::lock_guard<std::mutex> g(lock_);
    stream_.reset();
    if (started_.load() && openLocked()) {
        frameBase_.store(engine_.framePosition());
        stream_->requestStart();
    }
}

void OboeOutput::tuneBuffer() {
    std::lock_guard<std::mutex> g(lock_);
    if (!stream_) return;
    auto xr = stream_->getXRunCount();
    if (!xr) return;
    if (xr.value() > lastXruns_) {
        lastXruns_ = xr.value();
        const int32_t cur = stream_->getBufferSizeInFrames();
        const int32_t next = cur + stream_->getFramesPerBurst();
        if (next <= stream_->getBufferCapacityInFrames()) {
            stream_->setBufferSizeInFrames(next);
            LOGI("xrun algılandı, tampon %d -> %d", cur, stream_->getBufferSizeInFrames());
        }
    }
}

int32_t OboeOutput::xruns() {
    std::lock_guard<std::mutex> g(lock_);
    if (!stream_) return 0;
    auto xr = stream_->getXRunCount();
    return xr ? xr.value() : 0;
}

int32_t OboeOutput::bufferSize() {
    std::lock_guard<std::mutex> g(lock_);
    return stream_ ? stream_->getBufferSizeInFrames() : 0;
}

int32_t OboeOutput::burst() {
    std::lock_guard<std::mutex> g(lock_);
    return stream_ ? stream_->getFramesPerBurst() : 0;
}

int32_t OboeOutput::sampleRate() {
    std::lock_guard<std::mutex> g(lock_);
    return stream_ ? stream_->getSampleRate() : 0;
}

double OboeOutput::outputLatencyMs() {
    std::lock_guard<std::mutex> g(lock_);
    if (!stream_) return -1.0;
    auto l = stream_->calculateLatencyMillis();
    return l ? l.value() : -1.0;
}

bool OboeOutput::presentationTimeNs(int64_t engineFrame, int64_t& outNs) {
    std::lock_guard<std::mutex> g(lock_);
    if (!stream_) return false;
    auto ts = stream_->getTimestamp(CLOCK_MONOTONIC);
    if (!ts) return false;
    const int64_t streamFrame = engineFrame - frameBase_.load();
    const int64_t deltaFrames = streamFrame - ts.value().position;
    outNs = ts.value().timestamp + deltaFrames * 1000000000LL / stream_->getSampleRate();
    return true;
}

}  // namespace ghost
