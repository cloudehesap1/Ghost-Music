#include "Streamer.h"

#include <algorithm>
#include <chrono>

#include "../third_party/dr_flac.h"

#if defined(__ANDROID__) || defined(__linux__)
#include <sys/resource.h>
#include <unistd.h>
#endif

namespace ghost {

Streamer::Streamer(const SampleBank& bank, int slotCount) : bank_(bank), slots_(slotCount) {
    for (auto& s : slots_) s.ring.assign(static_cast<size_t>(kRingFrames) * 2, 0);
}

Streamer::~Streamer() {
    stop();
    for (auto& s : slots_) {
        if (s.decoder) drflac_close(static_cast<drflac*>(s.decoder));
        s.decoder = nullptr;
    }
}

void Streamer::start() {
    if (running_.exchange(true)) return;
    thread_ = std::thread([this] { run(); });
}

void Streamer::stop() {
    if (!running_.exchange(false)) return;
    if (thread_.joinable()) thread_.join();
}

void Streamer::syncSlot(StreamSlot& s) {
    const uint64_t req = s.request.load(std::memory_order_acquire);
    const uint32_t gen = genOf(req);
    if (gen == s.servingGen) return;
    // Yeni istek: eski çözücüyü kapat, yenisini aç (bellek ayırma burada, ses iş parçacığında değil).
    if (s.decoder) {
        drflac_close(static_cast<drflac*>(s.decoder));
        s.decoder = nullptr;
    }
    s.servingGen = gen;
    s.servingSample = static_cast<int>(valOf(req)) - 1;
    s.framesDone = 0;
    s.tailFrames = 0;
    if (s.servingSample >= 0 && s.servingSample < static_cast<int>(bank_.samples().size())) {
        const SampleInfo& info = bank_.samples()[s.servingSample];
        if (info.tailFrames > 0 && info.tail.data) {
            s.decoder = drflac_open_memory(info.tail.data, info.tail.size, nullptr);
            if (!s.decoder) {
                decodeErrors_.fetch_add(1, std::memory_order_relaxed);
            } else {
                s.tailFrames = static_cast<uint32_t>(info.tailFrames);
            }
        }
    }
    s.written.store(pack(gen, 0), std::memory_order_release);
}

bool Streamer::serviceOnce() {
    // En az dolu (en acil) yuvayı bul.
    StreamSlot* best = nullptr;
    uint32_t bestBuffered = 0xffffffffu;
    for (auto& s : slots_) {
        syncSlot(s);
        if (!s.decoder || s.framesDone >= s.tailFrames) continue;
        const uint64_t c = s.consumed.load(std::memory_order_acquire);
        const uint32_t cons = genOf(c) == s.servingGen ? valOf(c) : 0;
        const uint32_t buffered = s.framesDone > cons ? s.framesDone - cons : 0;
        if (buffered >= static_cast<uint32_t>(kStreamTargetFrames)) continue;
        if (buffered < bestBuffered) {
            bestBuffered = buffered;
            best = &s;
        }
    }
    if (!best) return false;
    StreamSlot& s = *best;
    const uint64_t c = s.consumed.load(std::memory_order_acquire);
    const uint32_t cons = genOf(c) == s.servingGen ? valOf(c) : 0;
    // Halka tamponda yer: okuyucunun hâlâ ihtiyaç duyduğu karelerin üzerine yazma.
    const int64_t space = static_cast<int64_t>(kRingFrames) - 8 - (static_cast<int64_t>(s.framesDone) - cons);
    int64_t n = std::min<int64_t>(kStreamChunkFrames, space);
    n = std::min<int64_t>(n, static_cast<int64_t>(s.tailFrames) - s.framesDone);
    if (n <= 0) return false;
    int64_t remaining = n;
    uint32_t pos = s.framesDone;
    while (remaining > 0) {
        const uint32_t idx = pos & kRingMask;
        const int64_t contiguous = std::min<int64_t>(remaining, kRingFrames - idx);
        const drflac_uint64 got = drflac_read_pcm_frames_s16(static_cast<drflac*>(s.decoder), static_cast<drflac_uint64>(contiguous),
                                                             s.ring.data() + static_cast<size_t>(idx) * 2);
        if (got == 0) {
            decodeErrors_.fetch_add(1, std::memory_order_relaxed);
            s.tailFrames = pos;  // akış bitti/bozuk: ses iş parçacığı tampon açlığında sönümleyecek
            break;
        }
        pos += static_cast<uint32_t>(got);
        remaining -= static_cast<int64_t>(got);
    }
    // Bu arada nesil değiştiyse yayınlama (bir sonraki turda sıfırdan başlanır).
    if (genOf(s.request.load(std::memory_order_acquire)) == s.servingGen) {
        s.framesDone = pos;
        s.written.store(pack(s.servingGen, pos), std::memory_order_release);
    }
    chunks_.fetch_add(1, std::memory_order_relaxed);
    return true;
}

void Streamer::serviceAll() {
    while (serviceOnce()) {
    }
}

void Streamer::run() {
#if defined(__ANDROID__)
    // Mümkünse ses önceliğine yakın bir öncelik iste; izin yoksa sessizce devam et.
    setpriority(PRIO_PROCESS, 0, -16);
#endif
    while (running_.load(std::memory_order_acquire)) {
        int worked = 0;
        while (serviceOnce() && worked < 64) ++worked;
        if (worked == 0) std::this_thread::sleep_for(std::chrono::milliseconds(2));
    }
}

}  // namespace ghost
