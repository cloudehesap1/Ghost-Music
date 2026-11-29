// Tail akıtıcı. Ses iş parçacığı ASLA dosya/asset okumaz veya FLAC çözmez:
// her sesin kuyruğu bu sınıfın kendi iş parçacığında çözülür ve sese ait kilitsiz halka tampona yazılır.
//
// Senkronizasyon: her yuva için 64-bit paketlenmiş atomikler (üst 32 bit = nesil, alt 32 bit = değer).
//   request  : ses iş parçacığı yazar  -> (nesil, örnekId+1)  (0 = dur)
//   written  : akıtıcı yazar           -> (nesil, yazılan kare sayısı)
//   consumed : ses iş parçacığı yazar  -> (nesil, artık gerekmeyen kare sayısı)
// Nesil eşleşmeyen değerler yok sayılır; böylece yeniden kullanılan yuvalarda eski veri okunmaz.
#pragma once

#include <atomic>
#include <cstdint>
#include <thread>
#include <vector>

#include "SampleBank.h"

namespace ghost {

constexpr int kRingFrames = 32768;            // ~0,68 sn @48 kHz
constexpr int kRingMask = kRingFrames - 1;
constexpr int kStreamTargetFrames = 24000;    // hedef ön tampon: 0,5 sn
constexpr int kStreamChunkFrames = 4096;

inline uint64_t pack(uint32_t gen, uint32_t v) { return (static_cast<uint64_t>(gen) << 32) | v; }
inline uint32_t genOf(uint64_t p) { return static_cast<uint32_t>(p >> 32); }
inline uint32_t valOf(uint64_t p) { return static_cast<uint32_t>(p & 0xffffffffu); }

struct StreamSlot {
    std::atomic<uint64_t> request{0};
    std::atomic<uint64_t> written{0};
    std::atomic<uint64_t> consumed{0};
    std::vector<int16_t> ring;  // kRingFrames * 2, yüklemede ayrılır

    // Sadece akıtıcı iş parçacığı:
    uint32_t servingGen = 0xffffffffu;
    int servingSample = -1;
    void* decoder = nullptr;  // drflac* (dr_flac anonim struct typedef kullandığı için void*)
    uint32_t framesDone = 0;
    uint32_t tailFrames = 0;
};

class Streamer {
public:
    Streamer(const SampleBank& bank, int slotCount);
    ~Streamer();

    void start();   // arka plan iş parçacığını başlatır
    void stop();
    // Testler için: tüm yuvaları hedef doluluğa kadar tek seferde besler (iş parçacığı olmadan).
    void serviceAll();

    StreamSlot& slot(int i) { return slots_[i]; }
    int slotCount() const { return static_cast<int>(slots_.size()); }
    uint64_t decodeErrors() const { return decodeErrors_.load(std::memory_order_relaxed); }
    uint64_t chunksDecoded() const { return chunks_.load(std::memory_order_relaxed); }

private:
    bool serviceOnce();  // bir yığın çözdüyse true
    void syncSlot(StreamSlot& s);
    void run();

    const SampleBank& bank_;
    std::vector<StreamSlot> slots_;
    std::thread thread_;
    std::atomic<bool> running_{false};
    std::atomic<uint64_t> decodeErrors_{0};
    std::atomic<uint64_t> chunks_{0};
};

}  // namespace ghost
