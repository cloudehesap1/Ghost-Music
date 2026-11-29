// Tek üretici / tek tüketici, kilitsiz, sabit kapasiteli kuyruk.
// Tüketici ses iş parçacığıdır: pop() bellek ayırmaz, kilit almaz, sistem çağrısı yapmaz.
#pragma once

#include <atomic>
#include <cstddef>

namespace ghost {

template <typename T, size_t CapacityPow2>
class SpscQueue {
    static_assert((CapacityPow2 & (CapacityPow2 - 1)) == 0, "kapasite 2'nin kuvveti olmalı");

public:
    bool push(const T& v) {
        const size_t w = write_.load(std::memory_order_relaxed);
        const size_t r = read_.load(std::memory_order_acquire);
        if (w - r >= CapacityPow2) return false;  // dolu
        buf_[w & (CapacityPow2 - 1)] = v;
        write_.store(w + 1, std::memory_order_release);
        return true;
    }

    bool pop(T& out) {
        const size_t r = read_.load(std::memory_order_relaxed);
        const size_t w = write_.load(std::memory_order_acquire);
        if (r == w) return false;
        out = buf_[r & (CapacityPow2 - 1)];
        read_.store(r + 1, std::memory_order_release);
        return true;
    }

private:
    T buf_[CapacityPow2];
    alignas(64) std::atomic<size_t> write_{0};
    alignas(64) std::atomic<size_t> read_{0};
};

}  // namespace ghost
