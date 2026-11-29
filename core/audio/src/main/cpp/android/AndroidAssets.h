#pragma once
#include <android/asset_manager.h>

#include <map>
#include <string>
#include <vector>

#include "../engine/AssetProvider.h"

namespace ghost {

// APK içindeki asset'lere doğrudan işaretçi verir. FLAC dosyaları sıkıştırılmadan paketlendiği için
// AAsset_getBuffer bellek eşlemesi döner (RAM'e kopyalanmaz).
class AndroidAssets : public AssetProvider {
public:
    explicit AndroidAssets(AAssetManager* mgr) : mgr_(mgr) {}
    ~AndroidAssets() override {
        for (AAsset* a : open_) AAsset_close(a);
    }
    bool open(const std::string& path, AssetBlob& out) override {
        AAsset* a = AAssetManager_open(mgr_, path.c_str(), AASSET_MODE_BUFFER);
        if (!a) return false;
        const void* buf = AAsset_getBuffer(a);
        if (!buf) {
            AAsset_close(a);
            return false;
        }
        out.data = static_cast<const uint8_t*>(buf);
        out.size = static_cast<size_t>(AAsset_getLength64(a));
        open_.push_back(a);
        return true;
    }
    bool readText(const std::string& path, std::string& out) override {
        AAsset* a = AAssetManager_open(mgr_, path.c_str(), AASSET_MODE_BUFFER);
        if (!a) return false;
        const size_t n = static_cast<size_t>(AAsset_getLength64(a));
        out.resize(n);
        const int r = AAsset_read(a, &out[0], n);
        AAsset_close(a);
        return r == static_cast<int>(n);
    }

private:
    AAssetManager* mgr_;
    std::vector<AAsset*> open_;
};

}  // namespace ghost
