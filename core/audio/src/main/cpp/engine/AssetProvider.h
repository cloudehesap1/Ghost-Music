// Ghost-Music ses motoru — asset erişim soyutlaması.
// Android'de AAssetManager, masaüstü testlerinde dosya sistemi kullanılır.
#pragma once

#include <cstddef>
#include <cstdint>
#include <string>

namespace ghost {

struct AssetBlob {
    const uint8_t* data = nullptr;
    size_t size = 0;
};

class AssetProvider {
public:
    virtual ~AssetProvider() = default;
    // Asset'in tüm içeriğine işaretçi verir. İşaretçi, provider yok edilene kadar geçerli kalır.
    // Sadece yükleme sırasında (ses iş parçacığı dışında) çağrılır.
    virtual bool open(const std::string& path, AssetBlob& out) = 0;
    virtual bool readText(const std::string& path, std::string& out) = 0;
};

}  // namespace ghost
