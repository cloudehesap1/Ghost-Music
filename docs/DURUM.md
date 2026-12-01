# Ghost-Music MVP — Durum raporu

> **30 Kasım güncellemesi (ilk cihaz geri bildirimi):** Piyano klavyesi düzeni ve parmak etrafındaki dikdörtgen tuşlar
> kaldırıldı. Artık her parmak sabit bir nota çalar (çift elde 10 nota, tek elde 5); elin konumu notayı değiştirmez.
> Ses şiddeti sabit (yarım kapama kısık çalmaz). Tam kapanmanın algılanmaması için kapanma ölçümüne 2B görüntü oranı
> eklendi, hız şartı kaldırıldı, el takibinin kopma eşikleri düşürüldü (0.5 → 0.3) ve kayıp toleransı 250 ms yapıldı.
> Ölçüm yöntemi değiştiği için eski kalibrasyonlar geçersizdir; yeniden kalibrasyon gerekir.
> **30 Kasım, 2. düzeltme:** Cihaz ekran görüntüsünde düz parmakların da "kapalı" okunduğu görüldü (3B açı ölçümü
> gerçek elde düz parmakta yüksek çıkıyor). Kapanma artık yalnızca 2B görüntü oranlarıyla ölçülüyor; baş parmak için
> uç–serçe kökü mesafesi kullanılıyor. Ekran görüntüsündeki poz kalıcı birim testi olarak eklendi.
> **30 Kasım, Hava gitarı:** Ayarlar → Enstrüman → "Hava gitarı". İki elde baş + işaret parmağı birleşince
> aralarında tel oluşur, eller ayrıldıkça uzar, parmaklar açılınca tel ekranda sabit kalır (en fazla 6 tel,
> "Telleri sil" düğmesi). Perde telin uzunluğundan gelir (uzun = pes, E2–E5, yarım tona yuvarlanır). Bir parmak ucu
> telin üzerinden geçince tel çalar. Ses: genişletilmiş Karplus-Strong tel sentezi (kayıt değil). Masaüstü testleri:
> perde sapması ≤ 0,04 cent, doğal sönüm (~6 sn E2), aynı tel tekrar çekilince üst üste binme yok.
> Teller uygulama kapanınca kaydedilmez.
> **30 Kasım, 2. tur:** Tel artık yalnızca iki elin tutma noktaları birbirine değince başlar. Geçiş hızı ses gücünü
> (30–127), tınının parlaklığını ve ekrandaki titreşim genliğini belirler. Gerçekçilik için akustik gitar gövde
> rezonansları (~102, 205, 395 Hz, 2,5 kHz), pena tıkırtısı ve çelik tele yakın döngü filtresi eklendi.
> Uygulama dikey ekrana geçti.
> **1 Aralık, Havada çizim modu:** Ayarlar → Mod → "Havada çizim". Baş + işaret parmağını birleştirince çizer
> (iki el aynı anda çizebilir). Altta 10 renk, üstte Kalem / Fırça / Neon / Sprey / Silgi / 3D / Geri al / Temizle;
> serçe parmağı ucu bir öğenin üzerinde 0,35 sn durunca seçilir (dolan halka gösterir). 3D açıkken yeni çizgiler
> derinlik taşır (el kameraya yaklaştıkça öne gelir, kalınlaşır, gölgesi uzar), boru gibi gölgelenir ve çizim
> yapılmıyorken sahne yavaşça sağa sola döner (çizerken düz konuma gelir, çizgi parmağın altından kaymasın diye).
> Çizimler uygulama kapanınca kaydedilmez.
> Aşağıdaki bölümlerde geçen "nota aralığı / C2–C7" ifadeleri bu güncellemeden öncesine aittir.

Bu belge, bu sürümde **gerçekten yapılanları**, **nasıl doğrulandığını** ve **henüz doğrulanmayanları** ayırır.
Önemli: Uygulama henüz hiçbir gerçek Android cihazda çalıştırılmadı. Geliştirme ortamında Android SDK ve
emülatör yoktu; derleme GitHub Actions'ta yapıldı. Aşağıdaki "cihaz testi" maddelerinin hepsi bekliyor.

## 1. Tamamlananlar (derleniyor, CI'da doğrulandı)

| Öncelik | Bileşen | Durum |
|---|---|---|
| 1 | Gradle çoklu modül iskeleti, GitHub Actions, APK (release + measure) | ✔ derleniyor, `ci-latest` ön-sürümüne yükleniyor |
| 2 | CameraX ön kamera, kare dönüştürme (döndürme + ayna), MediaPipe Hand Landmarker (2 el, GPU→CPU yedeği) | ✔ derleniyor · cihazda denenmedi |
| 3 | 10 bağımsız parmak kontrolcüsü, el konumu → nota aralığı (tek el C2–C7, çift el C2–B3 / C4–C7) | ✔ birim testleriyle doğrulandı · cihazda denenmedi |
| 4 | Salamander Grand Piano V3 (6 katman, C2–C7, doğal uzunluk), C++ sampler + Oboe | ✔ masaüstü testleriyle doğrulandı · cihazda dinlenmedi |
| 5 | Kalibrasyon (istemsiz hareket ölçümü, P10 kuralı, kayıtlı veride doğrulama), parmak başına ince ayar, DataStore ayarları | ✔ birim testi · cihazda denenmedi |
| 6 | Holografik sahne: ellerin üzerinde tuşlar, nota adları, halka ve nota efektleri, mini klavye | ✔ derleniyor · görsel olarak hiç görülmedi |
| 7 | Ölçüm/test ekranı (T1/T2, T4, T6, T7a/T7b, T12) + CSV dışa aktarma | ✔ derleniyor · cihazda çalıştırılmadı |

## 2. Test sonuçları

### Kotlin birim testleri (CI, JVM): 19/19 geçti
Sentetik el iskeletleriyle:
- Her parmak yalnızca kendi notasını kontrol eder (10 parmak sırayla: 10 nota, başka parmakta nota yok).
- 10 parmak aynı karede bükülünce 10 farklı nota, aynı kare kimliğiyle; sol el C2–B3, sağ el C4–C7 içinde.
- 4 parmak basılıyken 5. parmak tekrar tekrar vurur: basılı 4 nota kesilmez/yeniden tetiklenmez.
- El kayarken basılı notanın perdesi değişmez; yeni vuruş yeni aralıktan çalar.
- Bir el kadrajdan çıkınca yalnızca o elin 5 notası biter.
- Yavaş bükülme nota üretmez; kadraja yumruk hâlinde giren el, parmaklar açılmadan nota üretmez.
- Kalibrasyon: komşu parmakların %35 istemsiz eşlik ettiği tam simülasyonda 10 parmağın hepsi ≥ %95 isabet,
  0 yanlış nota; eşikler istemsiz hareketin üzerinde. Eşik hiçbir koşulda en zayıf kasıtlı vuruşun üstüne çıkmaz.

### Ses motoru masaüstü testleri (gerçek Salamander asset'leriyle; CI'da da çalışır)
Ayrıntı: [NATIVE_TEST_REPORT.md](NATIVE_TEST_REPORT.md)

| Test | Sonuç |
|---|---|
| Akıtma doğruluğu (RAM'deki baş → diskten akıtılan kuyruk geçişi) | referansa en büyük fark 1,5·10⁻⁸ (bit düzeyinde doğru), tampon açlığı 0 |
| T7a motor kısmı: aynı karedeki 10 nota | 0 kare fark; kuyruk iki bloğa bölünürse 4 ms |
| Basılı ses çalınmaz | 32 ses dolu, 98 sönen ses çalındı, çalınan basılı ses 0 |
| T19 hız → ses yüksekliği | düşüş yok; en büyük komşu adım 0,55 dB (hedef ≤ 1) |
| T20 perde (±1 yarım ton kaydırılmış notalar) | en büyük hata 0,33 cent (hedef ±3) |
| T22 farklı kayıtlardan komşu notalar | en büyük fark 1,71 dB (hedef ≤ 2) |
| T23 tekrar vuruş matrisi (6 perde × 3 hız × 4 sönüm × 3 aralık) | tık ölçüsü en kötü +0,6 dB (tık belirtisi yok) — dinleme testi bekliyor |
| Gerçek zamanlı yük (60 sn, CI sunucusu) | tampon açlığı 0; render p99 57 µs / 4000 µs bütçe — **telefon sonucu değildir** |

İlk turda T19 ve T22 **kalmıştı** (komşu kayıtlar arasında 11 dB'ye varan fark: Salamander kayıtlarının kendi
seviye tutarsızlığı). Düzeltme: her katmanda kayıt seviyeleri klavye boyunca yumuşatıldı (7 kayıtlık yerel
regresyon) ve kazanç nota başına hesaplandı. Düzeltme miktarı: ortanca 1,54 dB, en büyük 8,14 dB.

### 8 saniye kesim testi
126 kaydın 62'si 8. saniyede hâlâ −40 dB'den yüksek (bas notalarda −24 dB'ye kadar) → kesim duyulurdu.
**Karar: kesim uygulanmadı**, kayıtlar doğal uzunluğunda. Kuyruklar çalma sırasında APK içindeki FLAC'tan
anlık çözüldüğü için RAM'e yalnızca 1 sn'lik başlar (28,3 MB) girer; planlanan 171 MB disk önbelleği de gerekmedi.
Ayrıntı: [PIANO_ASSETS.md](PIANO_ASSETS.md)

### CI APK kontrolleri
- 16 KB: tüm `.so` dosyaları ≥ 16 KB LOAD hizalı, zip hizalaması uygun.
- FLAC ve model dosyaları sıkıştırılmadan paketleniyor (bellek eşlemesiyle okunur).
- APK boyutu: 83 MB (sesler ≈ 55 MB, el modeli 7,8 MB).
- El modeli SHA-256 ile sabitlendi: `fbc2a300…7cde1` (7 819 105 bayt).

## 3. Henüz doğrulanmayanlar (gerçek cihaz gerekli)

T1–T18'in hiçbiri cihazda çalıştırılmadı. Özellikle:
- **Gecikme (T12/T13):** hiç ölçülmedi. Hedefler (ortanca ≤ 100 ms, p95 ≤ 150 ms) garanti değildir.
- **T6 (%95 denemede 10/10 nota) ve T7a (p95 ≤ 20 ms):** masaüstünde motor kısmı geçti; kamera + el takibi ile
  gerçek değer bilinmiyor. Yumruk hâlinde parmakların birbirini kapatması en büyük risk.
- **Başlangıç eşikleri** (kalibrasyonsuz: 65° / 45°, 120°/sn; baş parmak 50°) tahmindir. İlk kullanımda kalibrasyon önerilir.
- **Ses iş parçacığı yükü, xrun, tampon açlığı** telefonda ölçülmedi.
- **Görsel** hiç görülmedi; tuş yerleşimi/boyutu gerçek ellerde ayar gerektirebilir.
- Bazı cihazlarda MediaPipe GPU yolu çalışmayabilir (otomatik CPU'ya geçer; daha yavaş).

## 4. Plandan sapmalar (bilerek yapılan)

| Konu | Plan | Uygulanan | Neden |
|---|---|---|---|
| Sürümler | AGP 9 / Compose 1.13 / MediaPipe 1.2.3 / CameraX 1.6.2 | AGP 8.7.3, Kotlin 2.1.0, Compose BOM 2024.12.01, CameraX 1.4.1, MediaPipe 0.10.29, Oboe 1.9.3, DataStore 1.1.1 | Yerelde derleme yapılamadı; iyi bilinen uyumlu bir set seçildi. Yükseltme ayrı bir adım. |
| Disk önbelleği | İlk açılışta 171 MB PCM | Yok — FLAC'tan anlık çözme | Daha az disk, kesim gerekmedi |
| Kalibrasyon vuruş sayısı | 10 / parmak | 8 / parmak | Süreyi kısaltmak için (10 parmak ≈ 2 dk) |
| El kaybı | anında | 120 ms tolerans | Tek karelik takip kopmalarında notalar kesilmesin |
| Ekran yönü | — | Yatay (sabit) | İki el yan yana; döndürme hatalarını önler |
| T3, T5, T9, T10, T11, T13 | otomatik | elle izlenir | Zaman; ölçüm ekranındaki canlı değerlerle izlenebilir |
| Siyah tuşlar | — | Yok (C majör) | Plan gereği MVP dışı |

## 5. Cihazda nasıl test edilir

1. [ci-latest](https://github.com/cloudehesap1/Ghost-Music/releases/tag/ci-latest) sayfasından
   `Ghost-Music-<sürüm>-olcum.apk` dosyasını indirip kurun (bilinmeyen kaynaklara izin gerekir).
2. Ayarlar → Kalibrasyon ve ince ayar → kalibrasyonu tamamlayın, Kaydet.
3. Başla ile çalın. Ayarlar → Ölçüm ve testler ekranında T1/T2, T4, T6/T7 testlerini çalıştırın.
4. "CSV paylaş" ile sonuç dosyasını gönderin; bir sonraki geliştirme turunda eşikler ve parametreler buna göre ayarlanır.
