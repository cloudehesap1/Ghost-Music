#include "SamplerEngine.h"

#include <algorithm>
#include <chrono>
#include <cmath>

namespace ghost {

namespace {
constexpr float kPi = 3.14159265358979f;
constexpr float kInv32768 = 1.0f / 32768.0f;
constexpr float kStarveFadeMs = 5.0f;
constexpr float kStealFadeMs = 3.0f;
constexpr float kEndEnv = 1.0e-4f;  // -80 dB

inline float dbToLin(float db) { return std::pow(10.0f, db / 20.0f); }

inline float hermite(float xm1, float x0, float x1, float x2, float t) {
    const float c1 = 0.5f * (x1 - xm1);
    const float c2 = xm1 - 2.5f * x0 + 2.0f * x1 - 0.5f * x2;
    const float c3 = 0.5f * (x2 - xm1) + 1.5f * (x0 - x1);
    return ((c3 * t + c2) * t + c1) * t + x0;
}

inline float softClip(float x) {
    const float a = std::fabs(x);
    if (a <= 0.9f) return x;
    const float y = 0.9f + 0.1f * std::tanh((a - 0.9f) / 0.1f);
    return x < 0 ? -y : y;
}
}  // namespace

struct Voice {
    enum State : uint8_t { Free = 0, Playing, Releasing, Killing };
    State state = Free;
    bool held = false;
    bool isNoise = false;
    bool starving = false;
    int finger = -1;
    int midi = 0;
    int vel = 0;
    int sampleIndex = -1;
    const SampleInfo* s = nullptr;
    const ReleaseInfo* r = nullptr;
    double pos = 0.0;
    double step = 1.0;
    float gain = 1.0f;
    float env = 1.0f;
    float relCoef = 1.0f;
    float killPos = 0.0f;
    float killLen = 1.0f;
    float killStartEnv = 1.0f;
    int killCurve = 0;
    uint32_t gen = 0;
    uint64_t serial = 0;
    int64_t startFrame = 0;
    float lastL = 0.0f;
    float lastR = 0.0f;
};

SamplerEngine::SamplerEngine(const SampleBank& bank)
    : bank_(bank), streamer_(new Streamer(bank, kVoicePool)), voices_(new Voice[kVoicePool]) {
    for (int& f : fingerVoice_) f = -1;
    setOutputSampleRate(bank.sampleRate());
}

SamplerEngine::~SamplerEngine() { streamer_->stop(); }

void SamplerEngine::setOutputSampleRate(int sr) {
    outRate_ = sr > 0 ? sr : 48000;
    strings_.setSampleRate(outRate_);
    rateRatio_ = static_cast<double>(bank_.sampleRate()) / static_cast<double>(outRate_);
}

bool SamplerEngine::post(const Event& e) {
    if (!queue_.push(e)) {
        stats_.droppedEvents.fetch_add(1, std::memory_order_relaxed);
        return false;
    }
    return true;
}

float SamplerEngine::releaseMsFor(int midi) const {
    const float t = std::max(0.0f, std::min(1.0f, (midi - 36) / 60.0f));  // C2..C7
    return params_.releaseMsLowPitch + t * (params_.releaseMsHighPitch - params_.releaseMsLowPitch);
}

float SamplerEngine::restrikeMsFor(int midi, int vel) const {
    const float tp = std::max(0.0f, std::min(1.0f, (midi - 36) / 60.0f));
    const float tv = std::max(0.0f, std::min(1.0f, (vel - 1) / 126.0f));
    const float ps = params_.restrikeScaleLowPitch + tp * (params_.restrikeScaleHighPitch - params_.restrikeScaleLowPitch);
    const float vs = params_.restrikeScaleSoft + tv * (params_.restrikeScaleHard - params_.restrikeScaleSoft);
    return std::max(1.0f, params_.restrikeFadeMs * ps * vs);
}

void SamplerEngine::startRelease(Voice& v) {
    if (v.state == Voice::Free || v.state == Voice::Killing) return;
    v.state = Voice::Releasing;
    const float n = std::max(1.0f, releaseMsFor(v.midi) * 0.001f * outRate_);
    v.relCoef = std::pow(10.0f, -3.0f / n);  // n karede -60 dB
}

void SamplerEngine::startKill(Voice& v, float ms, int curve) {
    if (v.state == Voice::Free) return;
    if (v.state == Voice::Killing) {
        // zaten sönüyorsa daha kısa olanı uygula
        const float remaining = (v.killLen - v.killPos);
        const float want = std::max(1.0f, ms * 0.001f * outRate_);
        if (want >= remaining) return;
    }
    v.killStartEnv = v.env;
    v.state = Voice::Killing;
    v.killPos = 0.0f;
    v.killLen = std::max(1.0f, ms * 0.001f * outRate_);
    v.killCurve = curve;
    v.held = false;
}

int SamplerEngine::allocateVoice() {
    int active = 0;
    for (int i = 0; i < kVoicePool; ++i) {
        const auto st = voices_[i].state;
        if (st != Voice::Free && st != Voice::Killing) ++active;
    }
    if (active >= effMax_) {
        // Basılı OLMAYAN seslerden en kısığını hızlıca söndür.
        int victim = -1;
        float best = 1e9f;
        for (int i = 0; i < kVoicePool; ++i) {
            Voice& v = voices_[i];
            if (v.state == Voice::Free || v.state == Voice::Killing || v.held) continue;
            const float level = v.env * v.gain;
            if (level < best) {
                best = level;
                victim = i;
            }
        }
        if (victim >= 0) {
            startKill(voices_[victim], kStealFadeMs, 0);
            stats_.stolenVoices.fetch_add(1, std::memory_order_relaxed);
        }
    }
    for (int i = 0; i < kVoicePool; ++i) {
        if (voices_[i].state == Voice::Free) return i;
    }
    // Tüm yuvalar dolu: sönmesi neredeyse bitmiş olanı devral.
    int victim = -1;
    float bestProgress = -1.0f;
    for (int i = 0; i < kVoicePool; ++i) {
        const Voice& v = voices_[i];
        if (v.state == Voice::Killing) {
            const float p = v.killPos / v.killLen;
            if (p > bestProgress) {
                bestProgress = p;
                victim = i;
            }
        }
    }
    if (victim < 0) {
        float best = 1e9f;
        for (int i = 0; i < kVoicePool; ++i) {
            const Voice& v = voices_[i];
            if (v.held) continue;
            if (v.env * v.gain < best) {
                best = v.env * v.gain;
                victim = i;
            }
        }
    }
    if (victim < 0) {
        stats_.heldVoicesStolen.fetch_add(1, std::memory_order_relaxed);  // tasarım gereği olmamalı
        return -1;
    }
    Voice& v = voices_[victim];
    if (v.finger >= 0 && fingerVoice_[v.finger] == victim) fingerVoice_[v.finger] = -1;
    v.state = Voice::Free;
    return victim;
}

void SamplerEngine::noteOn(int finger, int midi, int vel, const Event& e) {
    vel = std::max(1, std::min(127, vel));
    const SampleInfo* s = bank_.find(midi, vel);
    if (!s) {
        stats_.missingSamples.fetch_add(1, std::memory_order_relaxed);
        return;
    }
    if (finger >= 0 && finger < kNumFingers && fingerVoice_[finger] >= 0) {
        noteOff(finger);  // aynı parmak zaten basılıysa önce bırak (normalde olmaz)
    }
    // Tekrar vuruş: aynı parmak + aynı nota, hâlâ sönmekte olan ses.
    if (params_.restrikeMode == 0) {
        const float ms = restrikeMsFor(midi, vel);
        for (int i = 0; i < kVoicePool; ++i) {
            Voice& v = voices_[i];
            if (v.state == Voice::Releasing && !v.isNoise && v.finger == finger && v.midi == midi) {
                startKill(v, ms, params_.restrikeCurve);
            }
        }
    }
    const int idx = allocateVoice();
    if (idx < 0) return;
    Voice& v = voices_[idx];
    v.state = Voice::Playing;
    v.held = true;
    v.isNoise = false;
    v.starving = false;
    v.finger = finger;
    v.midi = midi;
    v.vel = vel;
    v.s = s;
    v.r = nullptr;
    v.sampleIndex = static_cast<int>(s - bank_.samples().data());
    v.pos = 0.0;
    v.step = std::pow(2.0, (midi - s->root + s->tuneCents / 100.0) / 12.0) * rateRatio_;
    v.gain = dbToLin(bank_.velocityGainDb(*s, vel));
    v.env = 1.0f;
    v.serial = ++serial_;
    v.startFrame = framePos_.load(std::memory_order_relaxed);
    v.lastL = v.lastR = 0.0f;
    // Akıtıcıya istek: yeni nesil.
    StreamSlot& slot = streamer_->slot(idx);
    v.gen += 1;
    slot.consumed.store(pack(v.gen, 0), std::memory_order_release);
    slot.request.store(pack(v.gen, s->tailFrames > 0 ? static_cast<uint32_t>(v.sampleIndex + 1) : 0u),
                       std::memory_order_release);
    if (finger >= 0 && finger < kNumFingers) fingerVoice_[finger] = idx;

    stats_.noteOns.fetch_add(1, std::memory_order_relaxed);
    // Gecikme ölçümü kaydı
    const uint32_t w = onsetWrite_.load(std::memory_order_relaxed);
    OnsetRecord& rec = onsets_[w % kOnsetRing];
    rec.seq.store(0, std::memory_order_relaxed);
    rec.captureNs.store(e.captureNs, std::memory_order_relaxed);
    rec.startFrame.store(v.startFrame, std::memory_order_relaxed);
    rec.frameId.store(e.frameId, std::memory_order_relaxed);
    rec.seq.store(w + 1, std::memory_order_release);
    onsetWrite_.store(w + 1, std::memory_order_release);
    // T7a: aynı kamera karesinden gelen notaların motor kaynaklı başlangıç farkı
    if (e.frameId == lastFrameId_) {
        const int64_t spread = v.startFrame - lastFrameMinStart_;
        if (spread > maxSpread_.load(std::memory_order_relaxed)) maxSpread_.store(spread, std::memory_order_relaxed);
    } else {
        lastFrameId_ = e.frameId;
        lastFrameMinStart_ = v.startFrame;
    }
}

void SamplerEngine::releaseNoise(int midi, int vel, double heldSec) {
    const ReleaseInfo* r = bank_.release(midi);
    if (!r || params_.releaseNoiseDb <= -90.0f) return;
    const int idx = allocateVoice();
    if (idx < 0) return;
    Voice& v = voices_[idx];
    const float vt = std::max(0.0f, std::min(1.0f, params_.releaseNoiseVeltrack));
    const float vn = vel / 127.0f;
    const float velLin = (1.0f - vt) + vt * vn * vn;
    float db = params_.releaseNoiseDb + 20.0f * std::log10(std::max(1e-4f, velLin)) - 2.0f * static_cast<float>(heldSec);
    v.state = Voice::Playing;
    v.held = false;
    v.isNoise = true;
    v.starving = false;
    v.finger = -1;
    v.midi = midi;
    v.vel = vel;
    v.s = nullptr;
    v.r = r;
    v.sampleIndex = -1;
    v.pos = 0.0;
    v.step = rateRatio_;
    v.gain = dbToLin(db);
    v.env = 1.0f;
    v.serial = ++serial_;
    v.startFrame = framePos_.load(std::memory_order_relaxed);
    StreamSlot& slot = streamer_->slot(idx);
    v.gen += 1;
    slot.request.store(pack(v.gen, 0), std::memory_order_release);
}

void SamplerEngine::noteOff(int finger) {
    if (finger < 0 || finger >= kNumFingers) return;
    const int idx = fingerVoice_[finger];
    if (idx < 0) return;
    fingerVoice_[finger] = -1;
    Voice& v = voices_[idx];
    if (!v.held) return;
    v.held = false;
    const double heldSec = static_cast<double>(framePos_.load(std::memory_order_relaxed) - v.startFrame) / outRate_;
    startRelease(v);
    stats_.noteOffs.fetch_add(1, std::memory_order_relaxed);
    releaseNoise(v.midi, v.vel, heldSec);
}

void SamplerEngine::handle(const Event& e) {
    switch (e.type) {
        case EventType::NoteOn: noteOn(e.finger, e.midi, e.vel, e); break;
        case EventType::NoteOff: noteOff(e.finger); break;
        case EventType::AllOff:
            for (int f = 0; f < kNumFingers; ++f) noteOff(f);
            break;
        case EventType::Pluck:
            strings_.pluck(e.finger, e.paramValue, e.vel / 127.0f, e.paramId / 100.0f);
            stats_.plucks.fetch_add(1, std::memory_order_relaxed);
            break;
        case EventType::Damp:
            if (e.finger == 255) strings_.dampAll(40.0f);
            else strings_.damp(e.finger, 40.0f);
            break;
        case EventType::SetParam:
            params_.set(static_cast<ParamId>(e.paramId), e.paramValue);
            if (static_cast<ParamId>(e.paramId) == ParamId::MaxVoices) {
                params_.maxVoices = std::max(12, std::min(kVoicePool - 4, params_.maxVoices));
                effMax_ = std::min(effMax_, params_.maxVoices);
                if (effMax_ < params_.maxVoices && !cheapInterp_) effMax_ = params_.maxVoices;
            }
            break;
    }
}

void SamplerEngine::renderVoice(Voice& v, int vi, float* out, int frames) {
    StreamSlot& slot = streamer_->slot(vi);
    uint32_t written = 0;
    int headFrames = 0;
    int total = 0;
    const int16_t* head = nullptr;
    if (v.isNoise) {
        head = v.r->pcm.data();
        headFrames = v.r->frames;
        total = v.r->frames;
    } else {
        head = v.s->head.data();
        headFrames = v.s->headFrames;
        total = v.s->totalFrames();
        const uint64_t w = slot.written.load(std::memory_order_acquire);
        written = genOf(w) == v.gen ? valOf(w) : 0;
    }
    const int16_t* ring = slot.ring.data();
    const bool cheap = cheapInterp_ && !v.held;

    auto fetch = [&](int64_t n, float& l, float& r) -> bool {
        if (n < 0) n = 0;
        if (n < headFrames) {
            l = head[n * 2] * kInv32768;
            r = head[n * 2 + 1] * kInv32768;
            return true;
        }
        if (n >= total) {
            l = r = 0.0f;
            return true;
        }
        const int64_t k = n - headFrames;
        if (k >= static_cast<int64_t>(written)) return false;  // tampon açlığı
        const int64_t idx = k & kRingMask;
        l = ring[idx * 2] * kInv32768;
        r = ring[idx * 2 + 1] * kInv32768;
        return true;
    };

    for (int i = 0; i < frames; ++i) {
        float L, R;
        if (v.starving) {
            L = v.lastL;
            R = v.lastR;
        } else {
            const int64_t ip = static_cast<int64_t>(v.pos);
            const float t = static_cast<float>(v.pos - static_cast<double>(ip));
            bool ok;
            if (cheap || (t == 0.0f && v.step == 1.0)) {
                float l0 = 0, r0 = 0, l1 = 0, r1 = 0;
                ok = fetch(ip, l0, r0) && fetch(ip + 1, l1, r1);
                L = l0 + (l1 - l0) * t;
                R = r0 + (r1 - r0) * t;
            } else {
                float lm = 0, rm = 0, l0 = 0, r0 = 0, l1 = 0, r1 = 0, l2 = 0, r2 = 0;
                ok = fetch(ip - 1, lm, rm) && fetch(ip, l0, r0) && fetch(ip + 1, l1, r1) && fetch(ip + 2, l2, r2);
                L = hermite(lm, l0, l1, l2, t);
                R = hermite(rm, r0, r1, r2, t);
            }
            if (!ok) {
                // Veri yok: ASLA bekleme. Son değeri tutup 5 ms içinde sönümle.
                v.starving = true;
                stats_.starvations.fetch_add(1, std::memory_order_relaxed);
                startKill(v, kStarveFadeMs, 0);
                L = v.lastL;
                R = v.lastR;
            } else {
                v.lastL = L;
                v.lastR = R;
            }
        }
        float e = v.env;
        if (v.state == Voice::Releasing) {
            v.env *= v.relCoef;
            e = v.env;
        } else if (v.state == Voice::Killing) {
            const float p = std::min(1.0f, v.killPos / v.killLen);
            float c;
            switch (v.killCurve) {
                case 1: c = std::cos(p * 0.5f * kPi); break;
                case 2: c = (p >= 1.0f) ? 0.0f : std::pow(10.0f, -3.0f * p); break;
                default: c = 1.0f - p; break;
            }
            e = v.killStartEnv * c;
            v.env = e;
            v.killPos += 1.0f;
        }
        const float g = v.gain * e;
        out[i * 2] += L * g;
        out[i * 2 + 1] += R * g;
        v.pos += v.step;
        const bool ended = static_cast<int64_t>(v.pos) >= total ||
                           (v.state == Voice::Releasing && v.env < kEndEnv) ||
                           (v.state == Voice::Killing && v.killPos >= v.killLen);
        if (ended) {
            if (v.finger >= 0 && v.finger < kNumFingers && fingerVoice_[v.finger] == vi) fingerVoice_[v.finger] = -1;
            v.state = Voice::Free;
            v.held = false;
            v.gen += 1;
            slot.request.store(pack(v.gen, 0), std::memory_order_release);
            return;
        }
    }
    if (!v.isNoise) {
        const int64_t need = static_cast<int64_t>(v.pos) - headFrames - 2;
        const uint32_t cons = need > 0 ? static_cast<uint32_t>(need) : 0u;
        slot.consumed.store(pack(v.gen, cons), std::memory_order_release);
    }
}

void SamplerEngine::adaptLoad(float load) {
    loadEma_ = loadEma_ * 0.95f + load * 0.05f;
    stats_.loadEma.store(loadEma_, std::memory_order_relaxed);
    if (load > stats_.loadMax.load(std::memory_order_relaxed)) stats_.loadMax.store(load, std::memory_order_relaxed);
    if (load > 1.0f) stats_.overloadBlocks.fetch_add(1, std::memory_order_relaxed);
    if (loadEma_ > params_.loadHigh) {
        lowLoadBlocks_ = 0;
        if (++highLoadBlocks_ > 100) {  // ~0,5 sn (192 karelik bloklarla)
            highLoadBlocks_ = 0;
            cheapInterp_ = true;
            effMax_ = std::max(16, effMax_ - 8);
        }
    } else if (loadEma_ < params_.loadLow) {
        highLoadBlocks_ = 0;
        if (++lowLoadBlocks_ > 400) {  // ~2 sn
            lowLoadBlocks_ = 0;
            effMax_ = std::min(params_.maxVoices, effMax_ + 8);
            if (effMax_ >= params_.maxVoices) cheapInterp_ = false;
        }
    } else {
        highLoadBlocks_ = lowLoadBlocks_ = 0;
    }
    stats_.effectiveMaxVoices.store(effMax_, std::memory_order_relaxed);
}

void SamplerEngine::render(float* out, int frames) {
    const auto t0 = std::chrono::steady_clock::now();
    std::fill(out, out + static_cast<size_t>(frames) * 2, 0.0f);
    Event e;
    int processed = 0;
    while (processed < 128 && queue_.pop(e)) {
        handle(e);
        ++processed;
    }
    int active = 0, held = 0;
    for (int i = 0; i < kVoicePool; ++i) {
        Voice& v = voices_[i];
        if (v.state == Voice::Free) continue;
        renderVoice(v, i, out, frames);
        if (v.state != Voice::Free && v.state != Voice::Killing) {
            ++active;
            if (v.held) ++held;
        }
    }
    strings_.render(out, frames);
    stats_.activeStrings.store(strings_.active(), std::memory_order_relaxed);
    const float master = dbToLin(params_.masterGainDb);
    for (int i = 0; i < frames * 2; ++i) out[i] = softClip(out[i] * master);

    framePos_.fetch_add(frames, std::memory_order_release);
    stats_.framesRendered.fetch_add(frames, std::memory_order_relaxed);
    stats_.callbacks.fetch_add(1, std::memory_order_relaxed);
    stats_.activeVoices.store(active, std::memory_order_relaxed);
    stats_.heldVoices.store(held, std::memory_order_relaxed);
    if (active > stats_.peakVoices.load(std::memory_order_relaxed)) stats_.peakVoices.store(active, std::memory_order_relaxed);
    const auto t1 = std::chrono::steady_clock::now();
    const double renderSec = std::chrono::duration<double>(t1 - t0).count();
    const double blockSec = static_cast<double>(frames) / outRate_;
    adaptLoad(static_cast<float>(renderSec / blockSec));
}

}  // namespace ghost
