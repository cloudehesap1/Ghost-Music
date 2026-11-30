// Ghost-Music ses motoru — masaüstü (host) testleri.
// Gerçek piyano asset'leriyle çalışır. Cihaz performansını ÖLÇMEZ; bunlar algoritma ve ses doğruluğu testleridir.
//
// Kullanım: engine_tests <assets/piano klasörü> <rapor.md> [--quick]
#include <algorithm>
#include <chrono>
#include <cmath>
#include <complex>
#include <cstdio>
#include <fstream>
#include <map>
#include <memory>
#include <random>
#include <sstream>
#include <string>
#include <thread>
#include <vector>

#include "../src/main/cpp/engine/AssetProvider.h"
#include "../src/main/cpp/engine/SampleBank.h"
#include "../src/main/cpp/engine/SamplerEngine.h"
#include "../src/main/cpp/third_party/dr_flac.h"

using namespace ghost;

namespace {

class FileAssets : public AssetProvider {
public:
    explicit FileAssets(std::string root) : root_(std::move(root)) {}
    bool open(const std::string& path, AssetBlob& out) override {
        auto it = files_.find(path);
        if (it == files_.end()) {
            std::ifstream f(root_ + "/" + path, std::ios::binary);
            if (!f) return false;
            std::vector<uint8_t> d((std::istreambuf_iterator<char>(f)), std::istreambuf_iterator<char>());
            it = files_.emplace(path, std::move(d)).first;
        }
        out.data = it->second.data();
        out.size = it->second.size();
        return true;
    }
    bool readText(const std::string& path, std::string& out) override {
        std::ifstream f(root_ + "/" + path);
        if (!f) return false;
        std::stringstream ss;
        ss << f.rdbuf();
        out = ss.str();
        return true;
    }

private:
    std::string root_;
    std::map<std::string, std::vector<uint8_t>> files_;
};

constexpr int kBlock = 192;
std::string gAssetRoot;
std::ostringstream gReport;
int gFailures = 0;

void line(const std::string& s) {
    gReport << s << "\n";
    std::printf("%s\n", s.c_str());
}

void verdict(const std::string& id, bool ok, const std::string& detail) {
    if (!ok) ++gFailures;
    line("| " + id + " | " + (ok ? "GEÇTİ" : "KALDI") + " | " + detail + " |");
}

std::string fmt(const char* f, double a) {
    char b[128];
    std::snprintf(b, sizeof b, f, a);
    return b;
}

Event on(int finger, int midi, int vel, int64_t frameId = 0) {
    Event e;
    e.type = EventType::NoteOn;
    e.finger = static_cast<uint8_t>(finger);
    e.midi = static_cast<uint8_t>(midi);
    e.vel = static_cast<uint8_t>(vel);
    e.frameId = frameId;
    return e;
}
Event off(int finger) {
    Event e;
    e.type = EventType::NoteOff;
    e.finger = static_cast<uint8_t>(finger);
    return e;
}
Event param(ParamId id, float v) {
    Event e;
    e.type = EventType::SetParam;
    e.paramId = static_cast<int>(id);
    e.paramValue = v;
    return e;
}

// Senkron render: her bloktan önce akıtıcı tamamen beslenir (deterministik).
std::vector<float> renderSync(SamplerEngine& eng, int frames) {
    std::vector<float> out(static_cast<size_t>(frames) * 2, 0.0f);
    std::vector<float> blk(kBlock * 2);
    for (int done = 0; done < frames; done += kBlock) {
        eng.streamer().serviceAll();
        const int n = std::min(kBlock, frames - done);
        eng.render(blk.data(), n);
        std::copy(blk.begin(), blk.begin() + n * 2, out.begin() + static_cast<size_t>(done) * 2);
    }
    return out;
}

double rmsDb(const std::vector<float>& x, int from, int to) {
    double s = 0;
    int n = 0;
    for (int i = from; i < to && i * 2 + 1 < static_cast<int>(x.size()); ++i) {
        const double m = 0.5 * (x[i * 2] + x[i * 2 + 1]);
        s += m * m;
        ++n;
    }
    return 10.0 * std::log10(s / std::max(1, n) + 1e-20);
}

// Yinelemeli radix-2 FFT
void fft(std::vector<std::complex<double>>& a) {
    const size_t n = a.size();
    for (size_t i = 1, j = 0; i < n; ++i) {
        size_t bit = n >> 1;
        for (; j & bit; bit >>= 1) j ^= bit;
        j ^= bit;
        if (i < j) std::swap(a[i], a[j]);
    }
    for (size_t len = 2; len <= n; len <<= 1) {
        const double ang = -2 * M_PI / static_cast<double>(len);
        const std::complex<double> wl(std::cos(ang), std::sin(ang));
        for (size_t i = 0; i < n; i += len) {
            std::complex<double> w(1);
            for (size_t j = 0; j < len / 2; ++j) {
                const auto u = a[i + j];
                const auto v = a[i + j + len / 2] * w;
                a[i + j] = u + v;
                a[i + j + len / 2] = u - v;
                w *= wl;
            }
        }
    }
}

std::vector<double> magSpectrum(const std::vector<float>& x, int from, int len, int nfft) {
    std::vector<std::complex<double>> a(nfft);
    for (int i = 0; i < len; ++i) {
        const double w = 0.5 - 0.5 * std::cos(2 * M_PI * i / (len - 1));
        const int k = from + i;
        const double m = k * 2 + 1 < static_cast<int>(x.size()) ? 0.5 * (x[k * 2] + x[k * 2 + 1]) : 0.0;
        a[i] = m * w;
    }
    fft(a);
    std::vector<double> mag(nfft / 2);
    for (int i = 0; i < nfft / 2; ++i) mag[i] = std::abs(a[i]);
    return mag;
}

double peakFreq(const std::vector<double>& mag, double binHz, double lo, double hi) {
    int best = -1;
    double bv = 0;
    for (int i = std::max(1, static_cast<int>(lo / binHz)); i < std::min(static_cast<int>(mag.size()) - 1, static_cast<int>(hi / binHz)); ++i) {
        if (mag[i] > bv) {
            bv = mag[i];
            best = i;
        }
    }
    if (best < 1) return 0;
    const double a = std::log(mag[best - 1] + 1e-30), b = std::log(mag[best] + 1e-30), c = std::log(mag[best + 1] + 1e-30);
    const double p = 0.5 * (a - c) / (a - 2 * b + c);
    return (best + p) * binHz;
}

struct Rig {
    FileAssets assets;
    SampleBank bank;
    std::unique_ptr<SamplerEngine> eng;
    explicit Rig(const std::string& root) : assets(root) {}
    bool load() {
        if (!bank.load(assets, "piano")) return false;
        eng.reset(new SamplerEngine(bank));
        eng->setOutputSampleRate(48000);
        return true;
    }
    void reset() {
        eng.reset(new SamplerEngine(bank));
        eng->setOutputSampleRate(48000);
    }
};

const char* kNoteNames[12] = {"C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"};
std::string nn(int m) { return std::string(kNoteNames[m % 12]) + std::to_string(m / 12 - 1); }

// ---------------------------------------------------------------------------
void testStreamingExact(Rig& rig) {
    // Kök nota, yeniden örnekleme yok (step==1): motor çıkışı = head+tail * kazanç olmalı (bit düzeyinde).
    const SampleInfo* s = rig.bank.find(48, 70);  // C3 kökü
    const int vel = 70;
    rig.reset();
    rig.eng->post(param(ParamId::MasterGainDb, 0.0f));
    rig.eng->post(on(0, 48, vel));
    const int frames = s->totalFrames() - 10;
    auto out = renderSync(*rig.eng, frames);
    // referans
    AssetBlob tb;
    std::vector<int16_t> tail(static_cast<size_t>(s->tailFrames) * 2);
    rig.assets.open("piano/" + std::string("C3_v8_t.flac"), tb);
    drflac* f = drflac_open_memory(tb.data, tb.size, nullptr);
    drflac_read_pcm_frames_s16(f, s->tailFrames, tail.data());
    drflac_close(f);
    const float g = std::pow(10.0f, rig.bank.velocityGainDb(*s, vel) / 20.0f);
    double maxDiff = 0;
    for (int i = 0; i < frames; ++i) {
        for (int c = 0; c < 2; ++c) {
            const int16_t v = i < s->headFrames ? s->head[i * 2 + c] : tail[(i - s->headFrames) * 2 + c];
            const double ref = v / 32768.0 * g;
            if (std::fabs(ref) > 0.85) continue;  // yumuşak kırpıcı bölgesi hariç
            maxDiff = std::max(maxDiff, std::fabs(ref - out[i * 2 + c]));
        }
    }
    verdict("Akıtma doğruluğu (head→tail geçişi)", maxDiff < 1e-5 && rig.eng->stats().starvations == 0,
            fmt("C3 v8, %.1f sn tam uzunluk; referansa en büyük fark ", frames / 48000.0) + fmt("%.2e", maxDiff) +
                ", tampon açlığı " + std::to_string(rig.eng->stats().starvations.load()));
}

void testVelocityMonotonic(Rig& rig, bool quick) {
    int worstMidi = 0, worstVel = 0;
    double worstStep = 0, worstDrop = 0;
    int dropMidi = 0, dropVel = 0;
    std::vector<int> midis;
    for (int m = 36; m <= 96; ++m) midis.push_back(m);
    if (quick) midis = {36, 48, 60, 72, 84, 96};
    std::vector<double> stepsAll;
    for (int m : midis) {
        double prev = -1e9;
        for (int vel = 1; vel <= 127; ++vel) {
            rig.reset();
            rig.eng->post(on(0, m, vel));
            auto out = renderSync(*rig.eng, 14400);
            const double db = rmsDb(out, 0, 14400);
            if (vel > 1) {
                const double st = db - prev;
                stepsAll.push_back(std::fabs(st));
                if (std::fabs(st) > worstStep) { worstStep = std::fabs(st); worstMidi = m; worstVel = vel; }
                if (-st > worstDrop) { worstDrop = -st; dropMidi = m; dropVel = vel; }
            }
            prev = db;
        }
    }
    std::sort(stepsAll.begin(), stepsAll.end());
    const double p99 = stepsAll[stepsAll.size() * 99 / 100];
    verdict("T19 Hız → ses yüksekliği tekdüzeliği", worstDrop <= 0.1,
            fmt("en büyük düşüş %.2f dB", worstDrop) + " (" + nn(dropMidi) + " hız " + std::to_string(dropVel) + ")");
    verdict("T19 Komşu hız adımı ≤ 1 dB", worstStep <= 1.0,
            fmt("en büyük adım %.2f dB", worstStep) + " (" + nn(worstMidi) + " hız " + std::to_string(worstVel) +
                fmt("), p99 adım %.2f dB", p99) + ", " + std::to_string(midis.size()) + " nota × 127 hız");
}

void testPitch(Rig& rig) {
    const int nfft = 65536;
    const double bin = 48000.0 / nfft;
    double worst = 0;
    std::string worstWhere;
    int n = 0;
    for (const auto& s : rig.bank.samples()) {
        if (s.layer != 3) continue;  // v8 katmanı
        for (int d : {-1, 1}) {
            const int m = s.root + d;
            if (m < s.loKey || m > s.hiKey) continue;
            rig.reset();
            rig.eng->post(on(0, s.root, 70));
            auto a = renderSync(*rig.eng, 4800 + 24000);
            rig.reset();
            rig.eng->post(on(0, m, 70));
            auto b = renderSync(*rig.eng, 4800 + 24000);
            const auto ma = magSpectrum(a, 4800, 24000, nfft);
            const auto mb = magSpectrum(b, 4800, 24000, nfft);
            const double fa = peakFreq(ma, bin, 100, 5000);
            const double exp = fa * std::pow(2.0, d / 12.0);
            const double fb = peakFreq(mb, bin, exp * std::pow(2.0, -0.4 / 12), exp * std::pow(2.0, 0.4 / 12));
            const double err = 1200.0 * std::log2(fb / fa) - 100.0 * d;
            ++n;
            if (std::fabs(err) > std::fabs(worst)) {
                worst = err;
                worstWhere = nn(m) + " (kök " + nn(s.root) + fmt(", kısmi %.0f Hz)", fa);
            }
        }
    }
    verdict("T20 Kaydırılmış nota perdesi ±3 cent", std::fabs(worst) <= 3.0,
            std::to_string(n) + " kaydırılmış nota; en büyük hata " + fmt("%.2f cent ", worst) + worstWhere);
}

void testAdjacentLevels(Rig& rig) {
    double worst = 0;
    std::string where;
    int n = 0;
    std::vector<double> all;
    const auto& L = rig.bank.layers();
    for (size_t li = 0; li < L.size(); ++li) {
        const int vel = static_cast<int>(L[li].centerVel);
        for (int root = 36; root + 3 <= 96; root += 3) {
            const int m1 = root + 1, m2 = root + 2;  // farklı kayıtlardan gelen komşu yarım tonlar
            rig.reset();
            rig.eng->post(on(0, m1, vel));
            auto a = renderSync(*rig.eng, 14400);
            rig.reset();
            rig.eng->post(on(0, m2, vel));
            auto b = renderSync(*rig.eng, 14400);
            const double d = rmsDb(b, 0, 14400) - rmsDb(a, 0, 14400);
            all.push_back(std::fabs(d));
            ++n;
            if (std::fabs(d) > std::fabs(worst)) {
                worst = d;
                where = nn(m1) + "→" + nn(m2) + " hız " + std::to_string(vel);
            }
        }
    }
    std::sort(all.begin(), all.end());
    const double med = all[all.size() / 2];
    const int over = static_cast<int>(std::count_if(all.begin(), all.end(), [](double v) { return v > 2.0; }));
    verdict("T22 Farklı kayıtlardan komşu notalar ≤ 2 dB", over == 0,
            std::to_string(n) + " çift; en büyük fark " + fmt("%.2f dB ", worst) + where + fmt(", ortanca %.2f dB", med) +
                ", 2 dB'yi aşan " + std::to_string(over));
}

// Eski kuyruğun sönümündeki tıkı ölçer: A (tam senaryo) - B (yeni nota tek başına) = eski sesin katkısı.
struct RestrikeResult { double clickRatio; double jumpDb; };

RestrikeResult restrikeCase(Rig& rig, int midi, int vel, float fadeMs, int curve, int intervalMs, int mode) {
    const int t1 = 4800;                                    // ilk vuruş 0.1 sn
    const int tOff = t1 + 24000;                            // 0.5 sn basılı
    const int tRe = tOff + intervalMs * 48;                 // parmak açıldıktan intervalMs sonra tekrar vuruş
    const int total = tRe + 9600;
    auto run = [&](bool withOld) {
        rig.reset();
        rig.eng->post(param(ParamId::RestrikeFadeMs, fadeMs));
        rig.eng->post(param(ParamId::RestrikeCurve, static_cast<float>(curve)));
        rig.eng->post(param(ParamId::RestrikeMode, static_cast<float>(mode)));
        rig.eng->post(param(ParamId::ReleaseNoiseDb, -120.0f));  // bırakma gürültüsü ölçümü karıştırmasın
        std::vector<float> out(static_cast<size_t>(total) * 2);
        std::vector<float> blk(kBlock * 2);
        for (int pos = 0; pos < total; pos += kBlock) {
            if (withOld && pos == (t1 / kBlock) * kBlock) rig.eng->post(on(0, midi, vel));
            if (withOld && pos == (tOff / kBlock) * kBlock) rig.eng->post(off(0));
            if (pos == (tRe / kBlock) * kBlock) rig.eng->post(on(0, midi, vel));
            rig.eng->streamer().serviceAll();
            const int n = std::min(kBlock, total - pos);
            rig.eng->render(blk.data(), n);
            std::copy(blk.begin(), blk.begin() + n * 2, out.begin() + static_cast<size_t>(pos) * 2);
        }
        return out;
    };
    auto A = run(true);
    auto B = run(false);
    const int t = (tRe / kBlock) * kBlock;
    std::vector<float> D(A.size());
    for (size_t i = 0; i < A.size(); ++i) D[i] = A[i] - B[i];
    // tık ölçüsü: ikinci fark (yüksek frekans) enerjisi, olaydan sonraki 5 ms / önceki 5 ms
    auto hf = [&](int from, int to) {
        double s = 0;
        for (int i = std::max(2, from); i < to; ++i) {
            for (int c = 0; c < 2; ++c) {
                const double d2 = D[i * 2 + c] - 2 * D[(i - 1) * 2 + c] + D[(i - 2) * 2 + c];
                s += d2 * d2;
            }
        }
        return s / std::max(1, to - from);
    };
    const double before = hf(t - 240, t);
    const double after = hf(t, t + 240);
    RestrikeResult r;
    r.clickRatio = 10.0 * std::log10((after + 1e-20) / (before + 1e-20));
    r.jumpDb = rmsDb(A, t, t + 960) - rmsDb(A, t - 960, t);
    return r;
}

void testRestrikeMatrix(Rig& rig, bool quick) {
    line("");
    line("### T23 Tekrar vuruş matrisi");
    line("Tık ölçüsü: eski sesin (A−B) yüksek frekans enerjisinin olay sonrası/öncesi oranı (dB). 0 dB civarı = tık yok;");
    line("+6 dB üzeri = sönüm sırasında duyulabilir bir geçiş bileşeni olabilir (dinleme testiyle doğrulanmalı).");
    line("");
    line("| Nota | Hız | Aralık (ms) | Sönüm 10 ms | 30 ms | 60 ms | 120 ms | 500 ms (SFZ) |");
    line("|---|---|---|---|---|---|---|---|");
    std::vector<int> notes = {36, 48, 60, 72, 84, 96};
    std::vector<int> vels = {30, 64, 120};
    std::vector<int> ints = {50, 150, 500};
    if (quick) { notes = {36, 60, 96}; vels = {64}; ints = {150}; }
    const std::vector<float> fades = {10, 30, 60, 120, 500};
    double worst30 = -1e9;
    for (int m : notes) for (int v : vels) for (int iv : ints) {
        std::string row = "| " + nn(m) + " | " + std::to_string(v) + " | " + std::to_string(iv) + " |";
        for (float f : fades) {
            const auto r = restrikeCase(rig, m, v, f, 1, iv, 0);
            row += fmt(" %+.1f", r.clickRatio) + " |";
            if (f == 30.0f) worst30 = std::max(worst30, r.clickRatio);
        }
        line(row);
    }
    line("");
    line(fmt("30 ms (varsayılan, eşit güç eğrisi) için en kötü tık ölçüsü: %+.1f dB. ", worst30) +
         "Varsayılan değer cihazda dinleme testinden sonra kesinleşecek; parametre çalışma sırasında değiştirilebilir.");
    line("");
}

void testSameFrameSpread(Rig& rig) {
    rig.reset();
    const int midis[10] = {36, 38, 40, 41, 43, 60, 62, 64, 65, 67};
    for (int f = 0; f < 10; ++f) rig.eng->post(on(f, midis[f], 90, 7));
    renderSync(*rig.eng, kBlock * 4);
    const int64_t s1 = rig.eng->maxSameFrameSpread();
    const int held = rig.eng->stats().heldVoices.load();
    rig.reset();
    for (int f = 0; f < 5; ++f) rig.eng->post(on(f, midis[f], 90, 8));
    renderSync(*rig.eng, kBlock);
    for (int f = 5; f < 10; ++f) rig.eng->post(on(f, midis[f], 90, 8));
    renderSync(*rig.eng, kBlock * 4);
    const int64_t s2 = rig.eng->maxSameFrameSpread();
    verdict("T7a (motor kısmı) 10 nota aynı kare", s1 == 0 && held == 10,
            "aynı blokta gelen 10 nota: fark " + std::to_string(s1) + " kare, basılı ses " + std::to_string(held));
    verdict("T7a (motor kısmı) kuyruk iki bloğa bölünürse", s2 * 1000.0 / 48000.0 <= 20.0,
            "fark " + std::to_string(s2) + " kare = " + fmt("%.1f ms", s2 * 1000.0 / 48000.0) +
                " (blok 192 kare; cihazda blok boyutu Oboe'ya bağlı)");
}

void testHeldNeverStolen(Rig& rig) {
    rig.reset();
    rig.eng->post(param(ParamId::RestrikeMode, 1.0f));  // eski kuyruklar söndürülmesin ki ses sayısı dolsun
    const int base[10] = {36, 38, 40, 41, 43, 60, 62, 64, 65, 67};
    // 10 parmak basılı
    for (int f = 0; f < 10; ++f) rig.eng->post(on(f, base[f], 100));
    renderSync(*rig.eng, kBlock * 10);
    // Parmak 0..4 hızlıca bas-bırak: sönen kuyruklar birikir (diğer 5 parmak basılı kalır)
    for (int k = 0; k < 60; ++k) {
        const int f = k % 5;
        rig.eng->post(off(f));
        rig.eng->post(on(f, base[f] + (k % 3), 100));
        renderSync(*rig.eng, kBlock * 3);
    }
    const auto& st = rig.eng->stats();
    verdict("Basılı ses hiçbir zaman çalınmaz", st.heldVoicesStolen == 0 && st.heldVoices == 10,
            "en yüksek eşzamanlı ses " + std::to_string(st.peakVoices.load()) + ", çalınan (sönen) ses " +
                std::to_string(st.stolenVoices.load()) + ", çalınan basılı ses " + std::to_string(st.heldVoicesStolen.load()) +
                ", sonunda basılı " + std::to_string(st.heldVoices.load()));
}

void testRealtimeStress(Rig& rig, int seconds) {
    // Gerçek akıtıcı iş parçacığıyla, gerçek zaman hızında render (192 kare/4 ms).
    rig.reset();
    rig.eng->streamer().start();
    std::mt19937 rng(42);
    const int base[10] = {36, 38, 40, 41, 43, 72, 74, 76, 77, 79};
    bool down[10] = {};
    int64_t nextToggle[10];
    for (int f = 0; f < 10; ++f) nextToggle[f] = 0;
    std::vector<float> blk(kBlock * 2);
    const auto start = std::chrono::steady_clock::now();
    const int blocks = seconds * 48000 / kBlock;
    double maxRenderUs = 0;
    std::vector<double> times;
    times.reserve(blocks);
    for (int b = 0; b < blocks; ++b) {
        const int64_t now = static_cast<int64_t>(b) * kBlock;
        const bool allPhase = (b / 1250) % 4 == 3;  // her 20 sn'nin son 5 sn'si: 10 parmak birden basılı
        for (int f = 0; f < 10; ++f) {
            if (allPhase) {
                if (!down[f]) { rig.eng->post(on(f, base[f], 100, b)); down[f] = true; }
                continue;
            }
            if (now >= nextToggle[f]) {
                if (down[f]) rig.eng->post(off(f));
                else rig.eng->post(on(f, base[f] + static_cast<int>(rng() % 5) * 2, 30 + static_cast<int>(rng() % 97), b));
                down[f] = !down[f];
                nextToggle[f] = now + 48 * (60 + static_cast<int>(rng() % 300));
            }
        }
        const auto t0 = std::chrono::steady_clock::now();
        rig.eng->render(blk.data(), kBlock);
        const auto t1 = std::chrono::steady_clock::now();
        const double us = std::chrono::duration<double, std::micro>(t1 - t0).count();
        times.push_back(us);
        maxRenderUs = std::max(maxRenderUs, us);
        std::this_thread::sleep_until(start + std::chrono::microseconds(static_cast<int64_t>((b + 1) * 4000)));
    }
    rig.eng->streamer().stop();
    std::sort(times.begin(), times.end());
    const double p50 = times[times.size() / 2], p99 = times[times.size() * 99 / 100], p999 = times[times.size() * 999 / 1000];
    const auto& st = rig.eng->stats();
    verdict("Gerçek zamanlı yük testi (masaüstü)", st.starvations == 0 && st.heldVoicesStolen == 0,
            std::to_string(seconds) + " sn, " + std::to_string(st.noteOns.load()) + " nota; tampon açlığı " +
                std::to_string(st.starvations.load()) + ", en yüksek ses " + std::to_string(st.peakVoices.load()) +
                fmt(", render süresi p50 %.0f µs", p50) + fmt(" / p99 %.0f µs", p99) + fmt(" / p99.9 %.0f µs", p999) +
                fmt(" / en uzun %.0f µs (blok bütçesi 4000 µs)", maxRenderUs) +
                " — masaüstü işlemci; telefon sonucu DEĞİLDİR");
}

Event pluckEv(int stringId, float hz, int amp = 110, int pan = 0) {
    Event e;
    e.type = EventType::Pluck;
    e.finger = static_cast<uint8_t>(stringId);
    e.paramValue = hz;
    e.vel = static_cast<uint8_t>(amp);
    e.paramId = pan;
    return e;
}

void testStrings(Rig& rig) {
    // Perde doğruluğu: sentezlenen telin temel frekansı (E2..E5)
    const int nfft = 65536;
    const double bin = 48000.0 / nfft;
    double worst = 0;
    std::string where;
    for (int m = 40; m <= 76; m += 3) {
        const double hz = 440.0 * std::pow(2.0, (m - 69) / 12.0);
        rig.reset();
        rig.eng->post(pluckEv(1, static_cast<float>(hz)));
        auto out = renderSync(*rig.eng, 4800 + 32768);
        const auto mag = magSpectrum(out, 4800, 32768, nfft);
        const double f = peakFreq(mag, bin, hz * std::pow(2.0, -1.0 / 12), hz * std::pow(2.0, 1.0 / 12));
        const double c = 1200.0 * std::log2(f / hz);
        if (std::fabs(c) > std::fabs(worst)) { worst = c; where = nn(m); }
    }
    verdict("Tel perdesi E2–E5 ±5 cent", std::fabs(worst) <= 5.0, fmt("en büyük sapma %.2f cent ", worst) + where);

    // Sönüm: sonsuza kadar çalmaz, NaN üretmez, ses yuvası serbest kalır
    rig.reset();
    rig.eng->post(pluckEv(2, 82.4f));
    rig.eng->post(pluckEv(3, 659.3f));
    bool nan = false;
    double peak = 0;
    int freedAt = -1;
    std::vector<float> blk(kBlock * 2);
    for (int b = 0; b < 48000 * 14 / kBlock; ++b) {
        rig.eng->render(blk.data(), kBlock);
        for (float x : blk) { if (std::isnan(x)) nan = true; peak = std::max(peak, static_cast<double>(std::fabs(x))); }
        if (freedAt < 0 && rig.eng->strings().active() == 0) freedAt = b;
    }
    verdict("Tel sönümü (E2 + E5)", !nan && freedAt >= 0 && peak < 0.99,
            "NaN " + std::string(nan ? "VAR" : "yok") + fmt(", tepe %.2f", peak) +
                (freedAt >= 0 ? fmt(", sesler %.1f sn'de serbest kaldı", freedAt * kBlock / 48000.0) : ", serbest kalmadı"));

    // Aynı tel yeniden çekilince eski titreşim söner (aynı tel için en fazla 1 ses + sönen 1 ses)
    rig.reset();
    for (int k = 0; k < 20; ++k) {
        rig.eng->post(pluckEv(4, 196.0f));
        renderSync(*rig.eng, kBlock * 4);
    }
    renderSync(*rig.eng, 4800);
    verdict("Aynı tel tekrar çekilince eski titreşim söner", rig.eng->strings().active() == 1,
            "20 hızlı çekişten sonra çalan tel sesi " + std::to_string(rig.eng->strings().active()));

    // Vuruş gücü: sert vuruş hem daha yüksek hem daha parlak olmalı
    auto centroid = [&](const std::vector<float>& x) {
        const auto mag = magSpectrum(x, 0, 16384, 16384);
        double num = 0, den = 0;
        for (size_t i = 1; i < mag.size(); ++i) { num += i * mag[i]; den += mag[i]; }
        return num / den * 48000.0 / 16384;
    };
    rig.reset();
    rig.eng->post(pluckEv(5, 110.0f, 35));
    auto soft = renderSync(*rig.eng, 16384);
    rig.reset();
    rig.eng->post(pluckEv(5, 110.0f, 127));
    auto hard = renderSync(*rig.eng, 16384);
    const double dDb = rmsDb(hard, 0, 9600) - rmsDb(soft, 0, 9600);
    const double cs = centroid(soft), ch = centroid(hard);
    verdict("Vuruş gücü: sert = yüksek + parlak", dDb > 6.0 && ch > cs * 1.2,
            fmt("sert vuruş %.1f dB daha yüksek", dDb) + fmt(", tını merkezi %.0f Hz", cs) + fmt(" → %.0f Hz", ch));

    // 6 tel + 10 piyano notası aynı anda: yük ve kırpılma
    rig.reset();
    for (int s = 0; s < 6; ++s) rig.eng->post(pluckEv(10 + s, 110.0f * (1 + s * 0.25f), 127, -80 + s * 30));
    for (int f = 0; f < 10; ++f) rig.eng->post(on(f, 60 + f, 100));
    const auto t0 = std::chrono::steady_clock::now();
    auto out = renderSync(*rig.eng, 48000);
    const double sec = std::chrono::duration<double>(std::chrono::steady_clock::now() - t0).count();
    double mx = 0;
    for (float x : out) mx = std::max(mx, static_cast<double>(std::fabs(x)));
    verdict("6 tel + 10 nota birlikte", mx <= 1.0, fmt("1 sn ses %.3f sn'de üretildi (masaüstü)", sec) + fmt(", tepe %.2f", mx));
}

}  // namespace

int main(int argc, char** argv) {
    if (argc < 3) {
        std::fprintf(stderr, "kullanım: %s <assets klasörü (piano/ içeren)> <rapor.md> [--quick]\n", argv[0]);
        return 2;
    }
    gAssetRoot = argv[1];
    const bool quick = argc > 3 && std::string(argv[3]) == "--quick";
    Rig rig(gAssetRoot);
    const auto t0 = std::chrono::steady_clock::now();
    if (!rig.load()) {
        std::fprintf(stderr, "yükleme hatası: %s\n", rig.bank.error().c_str());
        return 3;
    }
    const double loadSec = std::chrono::duration<double>(std::chrono::steady_clock::now() - t0).count();
    line("# Ses motoru masaüstü test raporu");
    line("");
    line("Bu testler bilgisayarda, gerçek Salamander asset'leriyle çalışır. Ses doğruluğunu ve algoritmayı doğrular;");
    line("**telefon performansını ölçmez.** Cihaz testleri (T1–T18) ayrı yapılmalıdır.");
    line("");
    line("Yükleme: " + std::to_string(rig.bank.samples().size()) + " örnek, RAM'deki head + release: " +
         fmt("%.1f MB", rig.bank.headBytes() / 1048576.0) + fmt(", masaüstünde yükleme süresi %.2f sn", loadSec));
    {
        std::vector<double> c;
        for (const auto& s : rig.bank.samples()) c.push_back(std::fabs(rig.bank.levelCorrectionDb(s)));
        std::sort(c.begin(), c.end());
        line(fmt("Kayıt seviye düzeltmesi (klavye boyunca yumuşatma): ortanca %.2f dB, ", c[c.size() / 2]) +
             fmt("en büyük %.2f dB", c.back()));
    }
    line("");
    line("| Test | Sonuç | Ayrıntı |");
    line("|---|---|---|");
    testStreamingExact(rig);
    testSameFrameSpread(rig);
    testHeldNeverStolen(rig);
    testPitch(rig);
    testAdjacentLevels(rig);
    testVelocityMonotonic(rig, quick);
    testStrings(rig);
    testRealtimeStress(rig, quick ? 10 : 60);
    testRestrikeMatrix(rig, quick);
    line(gFailures == 0 ? "**Tüm ölçütler geçti.**" : ("**Kalan ölçüt sayısı: " + std::to_string(gFailures) + "**"));
    std::ofstream(argv[2]) << gReport.str();
    return gFailures == 0 ? 0 : 1;
}
