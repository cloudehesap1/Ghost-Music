# Ses motoru masaüstü test raporu

Bu testler bilgisayarda, gerçek Salamander asset'leriyle çalışır. Ses doğruluğunu ve algoritmayı doğrular;
**telefon performansını ölçmez.** Cihaz testleri (T1–T18) ayrı yapılmalıdır.

Yükleme: 126 örnek, RAM'deki head + release: 28.3 MB, masaüstünde yükleme süresi 0.33 sn
Kayıt seviye düzeltmesi (klavye boyunca yumuşatma): ortanca 1.54 dB, en büyük 8.14 dB

| Test | Sonuç | Ayrıntı |
|---|---|---|
| Akıtma doğruluğu (head→tail geçişi) | GEÇTİ | C3 v8, 16.0 sn tam uzunluk; referansa en büyük fark 1.49e-08, tampon açlığı 0 |
| T7a (motor kısmı) 10 nota aynı kare | GEÇTİ | aynı blokta gelen 10 nota: fark 0 kare, basılı ses 10 |
| T7a (motor kısmı) kuyruk iki bloğa bölünürse | GEÇTİ | fark 192 kare = 4.0 ms (blok 192 kare; cihazda blok boyutu Oboe'ya bağlı) |
| Basılı ses hiçbir zaman çalınmaz | GEÇTİ | en yüksek eşzamanlı ses 32, çalınan (sönen) ses 98, çalınan basılı ses 0, sonunda basılı 10 |
| T20 Kaydırılmış nota perdesi ±3 cent | GEÇTİ | 42 kaydırılmış nota; en büyük hata -0.33 cent E6 (kök D#6, kısmi 1252 Hz) |
| T22 Farklı kayıtlardan komşu notalar ≤ 2 dB | GEÇTİ | 120 çift; en büyük fark -1.71 dB C#6→D6 hız 13, ortanca 0.45 dB, 2 dB'yi aşan 0 |
| T19 Hız → ses yüksekliği tekdüzeliği | GEÇTİ | en büyük düşüş 0.00 dB (C-1 hız 0) |
| T19 Komşu hız adımı ≤ 1 dB | GEÇTİ | en büyük adım 0.55 dB (B6 hız 37), p99 adım 0.49 dB, 61 nota × 127 hız |
| Tel perdesi E2–E5 ±5 cent | GEÇTİ | en büyük sapma -0.04 cent G2 |
| Tel sönümü (E2 + E5) | GEÇTİ | NaN yok, tepe 0.28, sesler 6.1 sn'de serbest kaldı |
| Aynı tel tekrar çekilince eski titreşim söner | GEÇTİ | 20 hızlı çekişten sonra çalan tel sesi 1 |
| Vuruş gücü: sert = yüksek + parlak | GEÇTİ | sert vuruş 9.9 dB daha yüksek, tını merkezi 2679 Hz → 3480 Hz |
| 6 tel + 10 nota birlikte | GEÇTİ | 1 sn ses 0.013 sn'de üretildi (masaüstü), tepe 0.95 |
| Gerçek zamanlı yük testi (masaüstü) | GEÇTİ | 60 sn, 1076 nota; tampon açlığı 0, en yüksek ses 32, render süresi p50 65 µs / p99 136 µs / p99.9 742 µs / en uzun 8071 µs (blok bütçesi 4000 µs) — masaüstü işlemci; telefon sonucu DEĞİLDİR |

### T23 Tekrar vuruş matrisi
Tık ölçüsü: eski sesin (A−B) yüksek frekans enerjisinin olay sonrası/öncesi oranı (dB). 0 dB civarı = tık yok;
+6 dB üzeri = sönüm sırasında duyulabilir bir geçiş bileşeni olabilir (dinleme testiyle doğrulanmalı).

| Nota | Hız | Aralık (ms) | Sönüm 10 ms | 30 ms | 60 ms | 120 ms | 500 ms (SFZ) |
|---|---|---|---|---|---|---|---|
| C2 | 30 | 50 | -0.2 | +0.5 | +0.5 | +0.6 | +0.6 |
| C2 | 30 | 150 | -0.7 | +0.0 | +0.1 | +0.1 | +0.1 |
| C2 | 30 | 500 | -2.4 | -1.6 | -1.5 | -1.5 | -1.5 |
| C2 | 64 | 50 | -2.5 | -1.8 | -1.8 | -1.7 | -1.7 |
| C2 | 64 | 150 | -1.4 | -0.7 | -0.6 | -0.6 | -0.6 |
| C2 | 64 | 500 | -4.3 | -3.4 | -3.3 | -3.3 | -3.3 |
| C2 | 120 | 50 | -1.0 | -0.2 | -0.2 | -0.1 | -0.1 |
| C2 | 120 | 150 | -0.2 | +0.5 | +0.6 | +0.6 | +0.6 |
| C2 | 120 | 500 | -2.8 | -2.1 | -2.1 | -2.0 | -2.0 |
| C3 | 30 | 50 | -0.2 | +0.5 | +0.6 | +0.6 | +0.6 |
| C3 | 30 | 150 | -0.5 | +0.2 | +0.2 | +0.2 | +0.3 |
| C3 | 30 | 500 | -0.8 | -0.2 | -0.1 | -0.1 | -0.1 |
| C3 | 64 | 50 | -1.1 | -0.3 | -0.2 | -0.2 | -0.2 |
| C3 | 64 | 150 | -0.9 | -0.1 | -0.1 | -0.0 | -0.0 |
| C3 | 64 | 500 | -0.9 | -0.1 | +0.0 | +0.0 | +0.0 |
| C3 | 120 | 50 | -1.3 | -0.5 | -0.4 | -0.4 | -0.4 |
| C3 | 120 | 150 | -2.1 | -1.4 | -1.3 | -1.3 | -1.3 |
| C3 | 120 | 500 | -1.6 | -0.9 | -0.8 | -0.8 | -0.8 |
| C4 | 30 | 50 | -1.1 | -0.5 | -0.4 | -0.4 | -0.4 |
| C4 | 30 | 150 | -1.3 | -0.6 | -0.5 | -0.5 | -0.5 |
| C4 | 30 | 500 | -1.0 | -0.3 | -0.2 | -0.2 | -0.2 |
| C4 | 64 | 50 | -1.5 | -0.7 | -0.6 | -0.6 | -0.6 |
| C4 | 64 | 150 | -1.2 | -0.4 | -0.4 | -0.4 | -0.3 |
| C4 | 64 | 500 | -1.9 | -1.1 | -1.0 | -1.0 | -1.0 |
| C4 | 120 | 50 | -1.2 | -0.4 | -0.4 | -0.4 | -0.3 |
| C4 | 120 | 150 | -1.2 | -0.3 | -0.2 | -0.2 | -0.2 |
| C4 | 120 | 500 | -0.6 | +0.1 | +0.2 | +0.2 | +0.2 |
| C5 | 30 | 50 | -1.5 | -0.8 | -0.7 | -0.7 | -0.7 |
| C5 | 30 | 150 | -0.7 | +0.1 | +0.1 | +0.2 | +0.2 |
| C5 | 30 | 500 | -0.4 | +0.2 | +0.3 | +0.3 | +0.3 |
| C5 | 64 | 50 | -1.1 | -0.3 | -0.3 | -0.2 | -0.2 |
| C5 | 64 | 150 | -0.8 | -0.0 | +0.1 | +0.1 | +0.1 |
| C5 | 64 | 500 | -0.8 | -0.1 | -0.0 | -0.0 | +0.0 |
| C5 | 120 | 50 | -1.3 | -0.5 | -0.4 | -0.4 | -0.4 |
| C5 | 120 | 150 | -1.0 | -0.2 | -0.1 | -0.1 | -0.1 |
| C5 | 120 | 500 | -1.1 | -0.3 | -0.2 | -0.2 | -0.2 |
| C6 | 30 | 50 | -1.1 | -0.4 | -0.3 | -0.3 | -0.3 |
| C6 | 30 | 150 | -1.4 | -0.6 | -0.5 | -0.5 | -0.5 |
| C6 | 30 | 500 | -0.9 | -0.2 | -0.1 | -0.1 | -0.1 |
| C6 | 64 | 50 | -1.3 | -0.6 | -0.5 | -0.5 | -0.5 |
| C6 | 64 | 150 | -1.1 | -0.4 | -0.3 | -0.3 | -0.3 |
| C6 | 64 | 500 | -0.9 | -0.1 | +0.0 | +0.0 | +0.0 |
| C6 | 120 | 50 | -1.3 | -0.5 | -0.4 | -0.4 | -0.4 |
| C6 | 120 | 150 | -1.6 | -0.9 | -0.8 | -0.8 | -0.8 |
| C6 | 120 | 500 | -1.1 | -0.4 | -0.4 | -0.3 | -0.3 |
| C7 | 30 | 50 | -1.1 | -0.3 | -0.2 | -0.2 | -0.1 |
| C7 | 30 | 150 | -0.9 | -0.1 | -0.0 | -0.0 | -0.0 |
| C7 | 30 | 500 | -0.4 | +0.5 | +0.6 | +0.6 | +0.6 |
| C7 | 64 | 50 | -0.7 | +0.1 | +0.1 | +0.2 | +0.2 |
| C7 | 64 | 150 | -1.4 | -0.7 | -0.6 | -0.6 | -0.6 |
| C7 | 64 | 500 | -1.2 | -0.5 | -0.4 | -0.4 | -0.4 |
| C7 | 120 | 50 | -2.1 | -1.3 | -1.2 | -1.2 | -1.2 |
| C7 | 120 | 150 | -1.4 | -0.6 | -0.5 | -0.5 | -0.5 |
| C7 | 120 | 500 | -0.9 | -0.2 | -0.3 | -0.2 | -0.2 |

30 ms (varsayılan, eşit güç eğrisi) için en kötü tık ölçüsü: +0.5 dB. Varsayılan değer cihazda dinleme testinden sonra kesinleşecek; parametre çalışma sırasında değiştirilebilir.

**Tüm ölçütler geçti.**
