#include "StringSynth.h"

#include <algorithm>
#include <cmath>

namespace ghost {

void Biquad::bandpass(float sr, float f, float q) {
    const float w = 2.0f * 3.14159265f * f / sr;
    const float alpha = std::sin(w) / (2.0f * q);
    const float a0 = 1.0f + alpha;
    b0 = alpha / a0;
    b1 = 0.0f;
    b2 = -alpha / a0;
    a1 = -2.0f * std::cos(w) / a0;
    a2 = (1.0f - alpha) / a0;
    x1 = x2 = y1 = y2 = 0.0f;
}

StringSynth::StringSynth() { setSampleRate(48000); }

void StringSynth::setSampleRate(int sr) {
    sr_ = sr > 0 ? sr : 48000;
    // Akustik gitar gövdesinin belirgin rezonansları (hava ~100 Hz, üst kapak ~200 Hz, ~400 Hz, parlaklık ~2.5 kHz)
    const float f[kBodyModes] = {102.0f, 205.0f, 395.0f, 2500.0f};
    const float q[kBodyModes] = {7.0f, 9.0f, 5.0f, 1.2f};
    for (int i = 0; i < kBodyModes; ++i) {
        bodyL_[i].bandpass(static_cast<float>(sr_), f[i], q[i]);
        bodyR_[i].bandpass(static_cast<float>(sr_), f[i], q[i]);
    }
}

float StringSynth::rnd() {
    // xorshift32 → [-1, 1)
    rng_ ^= rng_ << 13;
    rng_ ^= rng_ >> 17;
    rng_ ^= rng_ << 5;
    return static_cast<float>(rng_) / 2147483648.0f - 1.0f;
}

float StringSynth::decaySecondsFor(float f) const {
    // Gerçek gitarda pes teller daha uzun çınlar: ~6 sn (E2) … ~1.5 sn (E5)
    return std::max(1.2f, std::min(7.0f, 5.5f * std::sqrt(82.4f / f)));
}

void StringSynth::pluck(int stringId, float freqHz, float amp, float pan) {
    const float f = std::max(27.5f, std::min(1500.0f, freqHz));
    // Aynı tel hâlâ çalıyorsa gerçek telde olduğu gibi eski titreşim kısa sürede söner.
    damp(stringId, 15.0f);
    int idx = -1;
    for (int i = 0; i < kStringVoices; ++i) {
        if (!voices_[i].active) { idx = i; break; }
    }
    if (idx < 0) {  // en eski sesi devral
        uint64_t oldest = UINT64_MAX;
        for (int i = 0; i < kStringVoices; ++i) {
            if (voices_[i].serial < oldest) { oldest = voices_[i].serial; idx = i; }
        }
    }
    StringVoice& v = voices_[idx];
    v.active = true;
    v.damping = false;
    v.stringId = stringId;
    v.serial = ++serial_;
    // Döngü filtresi rho örnek gecikme ekler (düşük frekansta).
    v.rho = 0.32f + 0.1f * std::min(1.0f, f / 660.0f);
    v.delay = std::max(2.0f, static_cast<float>(sr_) / f - v.rho);
    const float t60 = decaySecondsFor(f);
    v.loopGain = std::pow(10.0f, -3.0f / (t60 * f));
    v.prev = 0.0f;
    v.dcX = v.dcY = 0.0f;
    const float amp01 = std::max(0.0f, std::min(1.0f, amp));
    // Pena tıkırtısı: sert vuruşta daha belirgin (~3 ms)
    v.click = static_cast<int>(0.003f * sr_);
    v.clickAmp = 0.25f * amp01 * amp01;
    v.clickLp = 0.0f;
    const float p = std::max(-1.0f, std::min(1.0f, pan));
    const float a = 1.5f * std::max(0.0f, std::min(1.0f, amp));  // tel, piyanoyla benzer algılanan seviyede
    v.gainL = a * std::sqrt(0.5f * (1.0f - p));
    v.gainR = a * std::sqrt(0.5f * (1.0f + p));
    v.peak = 1.0f;
    v.peakCount = 0;
    // Uyarım: tel ~%18 noktasından çekilmiş gibi (tarak filtresi) yumuşatılmış gürültü.
    const int period = static_cast<int>(v.delay) + 1;
    const int pick = std::max(1, static_cast<int>(period * 0.18f));
    float lp = 0.0f;
    float* tmp = scratch_;
    // Uyarım parlaklığı vuruş gücüne bağlı: yumuşak vuruş = daha koyu, sert vuruş = daha parlak tını
    const float bright = 0.18f + 0.7f * amp01;
    for (int i = 0; i < period; ++i) {
        lp += bright * (rnd() - lp);
        tmp[i] = lp;
    }
    std::fill(v.buf, v.buf + kStringDelay, 0.0f);
    float mean = 0.0f;
    for (int i = 0; i < period; ++i) {
        const float x = tmp[i] - (i >= pick ? tmp[i - pick] : 0.0f);
        v.buf[i] = x;
        mean += x;
    }
    mean /= period;
    float mx = 1e-6f;
    for (int i = 0; i < period; ++i) {
        v.buf[i] -= mean;
        mx = std::max(mx, std::fabs(v.buf[i]));
    }
    for (int i = 0; i < period; ++i) v.buf[i] /= mx;
    v.w = period;
}

void StringSynth::damp(int stringId, float ms) {
    for (auto& v : voices_) {
        if (v.active && !v.damping && v.stringId == stringId) {
            v.damping = true;
            v.dampPos = 0.0f;
            v.dampLen = std::max(1.0f, ms * 0.001f * sr_);
        }
    }
}

void StringSynth::dampAll(float ms) {
    for (auto& v : voices_) {
        if (v.active && !v.damping) {
            v.damping = true;
            v.dampPos = 0.0f;
            v.dampLen = std::max(1.0f, ms * 0.001f * sr_);
        }
    }
}

int StringSynth::active() const {
    int n = 0;
    for (const auto& v : voices_) n += v.active ? 1 : 0;
    return n;
}

void StringSynth::render(float* out, int frames) {
    for (int off = 0; off < frames; off += kChunk) {
        const int n = std::min(kChunk, frames - off);
        renderChunk(bus_, n);
        for (int i = 0; i < n; ++i) {
            const float l = bus_[i * 2], r = bus_[i * 2 + 1];
            float bl = 0.0f, br = 0.0f;
            for (int m = 0; m < kBodyModes; ++m) {
                bl += bodyGain_[m] * bodyL_[m].process(l);
                br += bodyGain_[m] * bodyR_[m].process(r);
            }
            // doğrudan tel sesi + gövde rezonansı
            out[(off + i) * 2] += 0.7f * l + 0.9f * bl;
            out[(off + i) * 2 + 1] += 0.7f * r + 0.9f * br;
        }
    }
}

void StringSynth::renderChunk(float* out, int frames) {
    std::fill(out, out + frames * 2, 0.0f);
    for (auto& v : voices_) {
        if (!v.active) continue;
        for (int i = 0; i < frames; ++i) {
            // kesirli gecikmeli okuma (doğrusal ara değerleme)
            float rp = static_cast<float>(v.w) - v.delay;
            while (rp < 0.0f) rp += kStringDelay;
            const int i0 = static_cast<int>(rp);
            const float fr = rp - static_cast<float>(i0);
            const float y0 = v.buf[i0 % kStringDelay];
            const float y1 = v.buf[(i0 + 1) % kStringDelay];
            const float y = y0 + (y1 - y0) * fr;
            // kayıplı alçak geçiren ve geri besleme
            const float fb = v.loopGain * ((1.0f - v.rho) * y + v.rho * v.prev);
            v.prev = y;
            v.buf[v.w] = fb;
            v.w = (v.w + 1) % kStringDelay;
            // DC engelleyici
            const float hp = y - v.dcX + 0.995f * v.dcY;
            v.dcX = y;
            v.dcY = hp;
            float g = 1.0f;
            if (v.damping) {
                g = 1.0f - v.dampPos / v.dampLen;
                v.dampPos += 1.0f;
                if (g <= 0.0f) {
                    v.active = false;
                    break;
                }
            }
            float sig = hp;
            if (v.click > 0) {
                v.clickLp += 0.6f * (rnd() - v.clickLp);
                sig += v.clickLp * v.clickAmp * (static_cast<float>(v.click) / (0.003f * sr_));
                --v.click;
            }
            out[i * 2] += sig * v.gainL * g;
            out[i * 2 + 1] += sig * v.gainR * g;
            // sessizliğe inince sesi serbest bırak
            v.peak = std::max(v.peak, std::fabs(y));
            if (++v.peakCount >= 4096) {
                v.peakCount = 0;
                if (v.peak < 1.0e-4f) {
                    v.active = false;
                    break;
                }
                v.peak = 0.0f;
            }
        }
    }
}

}  // namespace ghost
