# Piyano asset raporu (otomatik üretildi)

Kaynak: https://github.com/sfzinstruments/SalamanderGrandPiano @ `3382bf9496bba2486f5ab0de55a264d1dfc38404`

* Örnek dosyaları (head+tail, 16-bit FLAC): **52.7 MB**
* Tuş bırakma sesleri: **1.84 MB**
* RAM'deki head'ler (16-bit stereo, 1 sn): **23.1 MB**
* Tail toplamı çözülmüş hâlde: 276 MB (RAM'e alınmaz, APK içindeki FLAC'tan anlık çözülür; disk önbelleği yok)
* Baştaki sessizlik kırpması: ortanca 2.9 ms, en fazla 16.4 ms

## 8 saniye kesim testi
Kaydın 8. saniyesindeki seviye (tepe seviyeye göre, 50 ms RMS). -40 dB'den yüksek değerler sessiz bir ortamda açıkça duyulur.

| Nota | Uzunluk (sn, v8) | 8. sn seviyesi v1 / v8 / v16 (dB) |
|---|---|---|
| C2 | 22.3 | -24 / -30 / -31 |
| D#2 | 22.1 | -26 / -27 / -28 |
| F#2 | 20.5 | -32 / -34 / -34 |
| A2 | 15.9 | -24 / -24 / -25 |
| C3 | 16.0 | -34 / -40 / -40 |
| D#3 | 16.1 | -36 / -43 / -41 |
| F#3 | 16.1 | -19 / -38 / -44 |
| A3 | 15.6 | -15 / -36 / -40 |
| C4 | 16.2 | -30 / -38 / -40 |
| D#4 | 15.8 | -36 / -44 / -46 |
| F#4 | 14.7 | -32 / -43 / -47 |
| A4 | 13.3 | -31 / -43 / -49 |
| C5 | 15.6 | -27 / -37 / -47 |
| D#5 | 12.9 | -34 / -42 / -50 |
| F#5 | 11.9 | -34 / -48 / -52 |
| A5 | 10.5 | bitmiş / -40 / -50 |
| C6 | 6.2 | bitmiş / bitmiş / bitmiş |
| D#6 | 6.7 | bitmiş / bitmiş / bitmiş |
| F#6 | 5.8 | bitmiş / bitmiş / bitmiş |
| A6 | 6.8 | bitmiş / bitmiş / bitmiş |
| C7 | 4.1 | bitmiş / bitmiş / bitmiş |

8. saniyede hâlâ -40 dB'den yüksek olan kayıt sayısı: **62 / 126**.
Karar: 8 sn kesim uygulanmadı; kayıtlar doğal uzunluğunda (kaynağın bittiği yerde, ~-60 dB) bırakıldı.
Kuyruklar APK içindeki FLAC dosyalarından çalma sırasında ayrı bir iş parçacığında çözülerek akıtılır;
bu karar RAM kullanımını artırmaz (yalnızca 1 sn'lik head'ler RAM'de), yalnızca APK boyutunu etkiler.
