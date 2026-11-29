#include "SampleBank.h"

#include <algorithm>
#include <cmath>
#include <sstream>

#include "../third_party/dr_flac.h"

namespace ghost {

bool SampleBank::decodeAll(const AssetBlob& blob, std::vector<int16_t>& out, int& frames) {
    drflac* f = drflac_open_memory(blob.data, blob.size, nullptr);
    if (!f) return false;
    if (f->channels != 2 || f->sampleRate != static_cast<drflac_uint32>(sampleRate_)) {
        drflac_close(f);
        return false;
    }
    const drflac_uint64 n = f->totalPCMFrameCount;
    out.assign(static_cast<size_t>(n) * 2, 0);
    const drflac_uint64 got = drflac_read_pcm_frames_s16(f, n, out.data());
    drflac_close(f);
    frames = static_cast<int>(got);
    out.resize(static_cast<size_t>(got) * 2);
    return got > 0;
}

bool SampleBank::load(AssetProvider& assets, const std::string& dir) {
    std::string text;
    if (!assets.readText(dir + "/manifest.txt", text)) {
        error_ = "manifest okunamadı";
        return false;
    }
    std::istringstream in(text);
    std::string line;
    struct RelLine { int midi; std::string file; };
    std::vector<RelLine> rels;
    while (std::getline(in, line)) {
        if (line.empty() || line[0] == '#') continue;
        std::istringstream ls(line);
        std::string kind;
        ls >> kind;
        if (kind == "samplerate") {
            ls >> sampleRate_;
        } else if (kind == "layer") {
            int idx;
            LayerInfo L;
            ls >> idx >> L.origLayer >> L.loVel >> L.hiVel;
            L.centerVel = 0.5f * (L.loVel + L.hiVel);
            if (idx != static_cast<int>(layers_.size())) { error_ = "katman sırası bozuk"; return false; }
            layers_.push_back(L);
        } else if (kind == "sample") {
            SampleInfo s;
            std::string hname, tname;
            int hf = 0, tf = 0, lead = 0;
            ls >> s.id >> s.root >> s.loKey >> s.hiKey >> s.layer >> s.tuneCents >> hname >> tname >> hf >> tf >> s.rmsDb >> lead;
            if (ls.fail()) { error_ = "sample satırı bozuk: " + line; return false; }
            AssetBlob hb;
            if (!assets.open(dir + "/" + hname, hb) || !decodeAll(hb, s.head, s.headFrames)) {
                error_ = "head çözülemedi: " + hname;
                return false;
            }
            if (tname != "-") {
                if (!assets.open(dir + "/" + tname, s.tail)) { error_ = "tail açılamadı: " + tname; return false; }
                s.tailFrames = tf;
            }
            minMidi_ = std::min(minMidi_, s.loKey);
            maxMidi_ = std::max(maxMidi_, s.hiKey);
            samples_.push_back(std::move(s));
        } else if (kind == "release") {
            RelLine r;
            int frames;
            ls >> r.midi >> r.file >> frames;
            rels.push_back(r);
        }
    }
    if (layers_.empty() || samples_.empty()) { error_ = "manifest boş"; return false; }
    for (const auto& r : rels) {
        ReleaseInfo ri;
        ri.midi = r.midi;
        AssetBlob b;
        if (!assets.open(dir + "/" + r.file, b) || !decodeAll(b, ri.pcm, ri.frames)) {
            error_ = "release çözülemedi: " + r.file;
            return false;
        }
        releases_.push_back(std::move(ri));
    }
    // Katman RMS ortancaları
    for (size_t li = 0; li < layers_.size(); ++li) {
        std::vector<float> v;
        for (const auto& s : samples_) if (s.layer == static_cast<int>(li)) v.push_back(s.rmsDb);
        if (v.empty()) { error_ = "boş katman"; return false; }
        std::sort(v.begin(), v.end());
        layers_[li].rmsDb = v[v.size() / 2];
    }
    computeLevels();
    for (const auto& row : byRoot_) {
        for (int si : row) if (si < 0) { error_ = "eksik katman"; return false; }
    }
    lookup_.assign(128 * 8, -1);
    for (size_t i = 0; i < samples_.size(); ++i) {
        const auto& s = samples_[i];
        for (int m = s.loKey; m <= s.hiKey; ++m) {
            if (m >= 0 && m < 128 && s.layer < 8) lookup_[m * 8 + s.layer] = static_cast<int>(i);
        }
    }
    return true;
}

int SampleBank::layerForVelocity(int vel) const {
    for (size_t i = 0; i < layers_.size(); ++i) {
        if (vel >= layers_[i].loVel && vel <= layers_[i].hiVel) return static_cast<int>(i);
    }
    return vel < layers_.front().loVel ? 0 : static_cast<int>(layers_.size()) - 1;
}

const SampleInfo* SampleBank::find(int midi, int vel) const {
    if (midi < 0 || midi > 127) return nullptr;
    const int L = layerForVelocity(vel);
    const int idx = lookup_[midi * 8 + L];
    return idx >= 0 ? &samples_[idx] : nullptr;
}

const ReleaseInfo* SampleBank::release(int midi) const {
    for (const auto& r : releases_) if (r.midi == midi) return &r;
    return nullptr;
}

// Kayıt tutarsızlığı düzeltmesi: her katmanda kayıtların atak seviyesini kök notaya göre
// komşu 7 kayıtlık (±3) yerel doğrusal regresyonla yumuşat; katmanlar arasında en az 0.5 dB artış zorunlu.
void SampleBank::computeLevels() {
    const int nl = static_cast<int>(layers_.size());
    std::vector<int> roots;
    for (const auto& s : samples_) {
        if (std::find(roots.begin(), roots.end(), s.root) == roots.end()) roots.push_back(s.root);
    }
    std::sort(roots.begin(), roots.end());
    byRoot_.assign(roots.size(), std::vector<int>(nl, -1));
    for (size_t i = 0; i < samples_.size(); ++i) {
        const int ri = static_cast<int>(std::lower_bound(roots.begin(), roots.end(), samples_[i].root) - roots.begin());
        byRoot_[ri][samples_[i].layer] = static_cast<int>(i);
    }
    const int nr = static_cast<int>(roots.size());
    for (int L = 0; L < nl; ++L) {
        for (int ri = 0; ri < nr; ++ri) {
            const int a = std::max(0, ri - 3), b = std::min(nr - 1, ri + 3);
            double sx = 0, sy = 0, sxx = 0, sxy = 0;
            int n = 0;
            for (int k = a; k <= b; ++k) {
                const int si = byRoot_[k][L];
                if (si < 0) continue;
                const double x = roots[k], y = samples_[si].rmsDb;
                sx += x; sy += y; sxx += x * x; sxy += x * y; ++n;
            }
            const int si = byRoot_[ri][L];
            if (si < 0 || n == 0) continue;
            double fit = sy / n;
            const double den = n * sxx - sx * sx;
            if (n >= 3 && std::fabs(den) > 1e-9) {
                const double slope = (n * sxy - sx * sy) / den;
                fit = (sy - slope * sx) / n + slope * roots[ri];
            }
            const double corr = std::max(-9.0, std::min(9.0, fit - samples_[si].rmsDb));
            samples_[si].levelDb = static_cast<float>(samples_[si].rmsDb + corr);
        }
    }
    // katmanlar arasında tekdüzelik
    for (int ri = 0; ri < nr; ++ri) {
        float prev = -1e9f;
        for (int L = 0; L < nl; ++L) {
            const int si = byRoot_[ri][L];
            if (si < 0) continue;
            samples_[si].levelDb = std::max(samples_[si].levelDb, prev + 0.5f);
            prev = samples_[si].levelDb;
        }
    }
}

// Bu kök notanın katman merkez hızlarındaki seviyelerinden geçen parçalı doğrusal eğri.
float SampleBank::targetLoudnessDb(int root, float vel) const {
    int ri = -1;
    for (size_t k = 0; k < byRoot_.size(); ++k) {
        const int si = byRoot_[k][0];
        if (si >= 0 && samples_[si].root == root) { ri = static_cast<int>(k); break; }
    }
    if (ri < 0) return 0.0f;
    const auto& row = byRoot_[ri];
    const size_t n = layers_.size();
    auto lv = [&](size_t L) { return samples_[row[L]].levelDb; };
    auto cv = [&](size_t L) { return layers_[L].centerVel; };
    if (n == 1) return lv(0);
    if (vel <= cv(0)) {
        const float slope = (lv(1) - lv(0)) / (cv(1) - cv(0));
        return lv(0) + slope * (vel - cv(0));
    }
    for (size_t i = 0; i + 1 < n; ++i) {
        if (vel <= cv(i + 1)) {
            const float t = (vel - cv(i)) / (cv(i + 1) - cv(i));
            return lv(i) + t * (lv(i + 1) - lv(i));
        }
    }
    const float slope = (lv(n - 1) - lv(n - 2)) / (cv(n - 1) - cv(n - 2));
    return lv(n - 1) + slope * (vel - cv(n - 1));
}

float SampleBank::velocityGainDb(const SampleInfo& s, int vel) const {
    const float g = targetLoudnessDb(s.root, static_cast<float>(vel)) - s.rmsDb;
    return std::max(-30.0f, std::min(12.0f, g));
}

size_t SampleBank::headBytes() const {
    size_t b = 0;
    for (const auto& s : samples_) b += s.head.size() * sizeof(int16_t);
    for (const auto& r : releases_) b += r.pcm.size() * sizeof(int16_t);
    return b;
}

}  // namespace ghost
