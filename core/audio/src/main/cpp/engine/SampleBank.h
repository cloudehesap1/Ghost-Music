// Piyano örnek bankası: manifest okuma, head'leri RAM'e çözme, tail'lere işaretçi tutma.
#pragma once

#include <cstdint>
#include <string>
#include <vector>

#include "AssetProvider.h"

namespace ghost {

struct LayerInfo {
    int origLayer = 0;
    int loVel = 1;
    int hiVel = 127;
    float rmsDb = 0.0f;      // bu katmandaki kayıtların ilk 1 sn RMS ortancası
    float centerVel = 64.0f;
};

struct SampleInfo {
    int id = 0;
    int root = 60;
    int loKey = 60;
    int hiKey = 60;
    int layer = 0;
    float tuneCents = 0.0f;
    float rmsDb = 0.0f;         // kaydın ölçülmüş atak RMS'i (ilk 300 ms)
    float levelDb = 0.0f;       // klavye boyunca yumuşatılmış hedef seviye (kayıt tutarsızlığı düzeltmesi)
    std::vector<int16_t> head;  // stereo interleaved, RAM'de
    int headFrames = 0;
    AssetBlob tail;             // FLAC (sıkıştırılmış), akıtıcı iş parçacığı çözer
    int tailFrames = 0;
    int totalFrames() const { return headFrames + tailFrames; }
};

struct ReleaseInfo {
    int midi = 0;
    std::vector<int16_t> pcm;   // stereo interleaved, RAM'de
    int frames = 0;
};

class SampleBank {
public:
    // Yükleme: ses iş parçacığı dışında çağrılır. Hata olursa false ve error() dolu.
    bool load(AssetProvider& assets, const std::string& dir);

    int sampleRate() const { return sampleRate_; }
    const std::vector<SampleInfo>& samples() const { return samples_; }
    const std::vector<LayerInfo>& layers() const { return layers_; }
    const SampleInfo* find(int midi, int vel) const;
    const ReleaseInfo* release(int midi) const;
    int layerForVelocity(int vel) const;
    // Kazanç (dB): çıkış atak seviyesi, bu kök notanın katman seviyelerinden geçen
    // parçalı doğrusal eğriyi izler -> katman sınırlarında ve komşu kayıtlar arasında süreklilik.
    float velocityGainDb(const SampleInfo& s, int vel) const;
    float levelCorrectionDb(const SampleInfo& s) const { return s.levelDb - s.rmsDb; }
    int minMidi() const { return minMidi_; }
    int maxMidi() const { return maxMidi_; }
    size_t headBytes() const;
    const std::string& error() const { return error_; }

private:
    bool decodeAll(const AssetBlob& blob, std::vector<int16_t>& out, int& frames);
    float targetLoudnessDb(int root, float vel) const;
    void computeLevels();

    int sampleRate_ = 48000;
    std::vector<LayerInfo> layers_;
    std::vector<SampleInfo> samples_;
    std::vector<ReleaseInfo> releases_;
    // midi*8 + layer -> örnek indeksi (hızlı arama, ses iş parçacığında bellek ayırmaz)
    std::vector<int> lookup_;
    // kök nota -> katman -> örnek indeksi
    std::vector<std::vector<int>> byRoot_;
    int minMidi_ = 127;
    int maxMidi_ = 0;
    std::string error_;
};

}  // namespace ghost
