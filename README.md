# Ghost-Music

Ön kamerayla ellerinizi ve parmaklarınızı tanıyan; her parmağın kendi notasını çaldığı Android uygulaması (ses: piyano kayıtları).

**Durum: MVP.** Bu sürümün neyi yapıp neyi yapmadığı ve test sonuçları için
[docs/DURUM.md](docs/DURUM.md) dosyasına bakın.

## Nasıl çalışır

- **10 parmak = 10 nota:** Her parmak sabit bir notayı çalar; elin konumu notayı değiştirmez. Parmağı kapatınca nota
  başlar, açınca biter. Yarım kapatmak da tam kapatmak da aynı (normal) şiddette çalar. 10 parmak birlikte kapanırsa
  10 nota birlikte çalar. Çift el: sol serçe→baş C4 D4 E4 F4 G4, sağ baş→serçe A4 B4 C5 D5 E5. Tek el: C4–G4.
- **Kapanma ölçümü:** MediaPipe 3B eklem açıları ile görüntüdeki parmak ucu–bilek mesafesinin büyüğü kullanılır
  (avuç kameraya dönükken tam kapanmanın da algılanması için).
- **Ses:** Salamander Grand Piano V3 (Alexander Holm, CC BY 3.0) — 6 hız katmanı, C2–C7, doğal uzunlukta kuyruklar.
  C++ sampler + Oboe (düşük gecikme). Ses iş parçacığı hiçbir zaman dosya okumaz veya FLAC çözmez.
- **Kalibrasyon:** Her parmağın istemsiz hareketi ölçülür; eşik, kasıtlı vuruşların en zayıflarının altında kalacak
  şekilde belirlenir ve kayıtlı veri üzerinde doğrulanır. Parmak başına ince ayar yapılabilir.

## Proje yapısı

| Modül | İçerik |
|---|---|
| `app` | Compose arayüzü, holografik sahne (`StageView`), ölçüm/test ekranı |
| `core/camera` | CameraX ön kamera, kare dönüştürme (döndürme + ayna) |
| `core/handtracking` | MediaPipe Hand Landmarker sarmalayıcısı (model derlemede indirilir) |
| `core/audio` | C++ ses motoru (sampler, akıtıcı, Oboe çıkışı, JNI) + piyano asset'leri |
| `core/settings` | DataStore ayarları |
| `instruments/piano` | Parmak kontrolcüleri, nota aralıkları, el eşleme, kalibrasyon (+ JVM birim testleri) |
| `tools/build_piano_assets.py` | Salamander kaynaklarından asset üretimi (yeniden üretilebilir) |
| `core/audio/native-tests` | Ses motoru masaüstü testleri (gerçek asset'lerle) |

## Derleme

```
./gradlew :app:assembleRelease      # normal sürüm
./gradlew :app:assembleMeasure      # ölçüm ve test ekranları açık sürüm
./gradlew :instruments:piano:testDebugUnitTest
```

İlk derlemede MediaPipe el modeli (`hand_landmarker.task`, Apache 2.0) Google'ın sunucusundan indirilir.
GitHub Actions her push'ta testleri çalıştırır, APK'ları derler ve `main` dalı için
[ci-latest](../../releases/tag/ci-latest) ön-sürümüne yükler.

> APK'lar depodaki **test anahtarıyla** (`app/test-signing.keystore`) imzalanır. Bu anahtar yalnızca test içindir;
> Play Store'a yüklenecek sürüm kendi gizli anahtarınızla imzalanmalıdır.

## Piyano asset'lerini yeniden üretme

```
git clone https://github.com/sfzinstruments/SalamanderGrandPiano  # commit 3382bf9
python3 tools/build_piano_assets.py SalamanderGrandPiano core/audio/src/main/assets/piano --report docs/PIANO_ASSETS.md
```

`core/audio/src/main/assets/piano/source_sha256.txt`, kaynak deposundaki 641 dosyanın tamamının SHA-256 listesidir
(ileride 16 katmanın tamamına geçiş için kaynak doğrulaması).

## Lisanslar

Uygulama içindeki *Ayarlar → Lisanslar ve atıflar* ekranında ve `app/src/main/assets/licenses/` klasöründe.
