#!/usr/bin/env python3
"""Ghost-Music piyano asset üretici.

Kaynak: Salamander Grand Piano V3 (Alexander Holm), CC BY 3.0
        https://github.com/sfzinstruments/SalamanderGrandPiano  (commit 3382bf9496bba2486f5ab0de55a264d1dfc38404)

Kullanım:
    python3 tools/build_piano_assets.py <SalamanderGrandPiano klasörü> <çıktı klasörü> [--report rapor.md]

Yapılanlar (her kayıt için):
  * 24-bit FLAC -> float olarak çözülür (ffmpeg).
  * Baştaki sessizlik kırpılır (tepe seviyenin -50 dB altındaki ilk örnekten 1 ms önce).
  * Kayıt doğal uzunluğunda bırakılır (8 sn kesim YOK - bkz. rapor); sonuna 50 ms sönüm eklenir.
  * İlk HEAD_SEC saniye "head", kalanı "tail" olarak ayrı 16-bit FLAC dosyalarına yazılır (TPDF dither).
  * Manifest (manifest.txt) ve kaynak doğrulama listesi (source_sha256.txt) üretilir.
"""
import argparse
import hashlib
import os
import subprocess
import sys

import numpy as np

SR = 48000
HEAD_SEC = 1.0
SOURCE_URL = "https://github.com/sfzinstruments/SalamanderGrandPiano"
SOURCE_COMMIT = "3382bf9496bba2486f5ab0de55a264d1dfc38404"

# MVP aralığı: C2..C7 için gereken kayıtlı notalar (her minör üçlüde bir)
NOTES = ["C2", "D#2", "F#2", "A2", "C3", "D#3", "F#3", "A3", "C4", "D#4", "F#4", "A4",
         "C5", "D#5", "F#5", "A5", "C6", "D#6", "F#6", "A6", "C7"]
# Seçilen 6 katman ve Salamander'ın orijinal hız aralıklarının birleştirilmiş hâli
LAYERS = [  # (orijinal katman, lovel, hivel)
    (1, 1, 26),
    (2, 27, 36),
    (4, 37, 50),
    (8, 51, 80),
    (13, 81, 112),
    (16, 113, 127),
]
NAME_TO_SEMI = {"C": 0, "C#": 1, "D": 2, "D#": 3, "E": 4, "F": 5, "F#": 6, "G": 7, "G#": 8, "A": 9, "A#": 10, "B": 11}


def midi_of(note):
    name, octv = note[:-1], int(note[-1])
    return 12 * (octv + 1) + NAME_TO_SEMI[name]


def safe(note):
    return note.replace("#", "s")


def decode(path):
    raw = subprocess.run(["ffmpeg", "-v", "error", "-i", path, "-f", "f32le", "-acodec", "pcm_f32le",
                          "-ar", str(SR), "-ac", "2", "-"], capture_output=True, check=True).stdout
    return np.frombuffer(raw, dtype=np.float32).reshape(-1, 2).copy()


def encode_flac16(x, path):
    """float stereo -> 16-bit FLAC, TPDF dither."""
    rng = np.random.default_rng(1234)
    lsb = 1.0 / 32768.0
    tpdf = (rng.random(x.shape) - rng.random(x.shape)) * lsb
    y = np.clip(x + tpdf, -1.0, 1.0 - lsb)
    pcm = np.round(y * 32767.0).astype("<i2")
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-f", "s16le", "-ar", str(SR), "-ac", "2", "-i", "-",
                    "-c:a", "flac", "-compression_level", "8", path], input=pcm.tobytes(), check=True)


def env_db(mono, win):
    n = len(mono) // win
    e = np.sqrt((mono[: n * win].reshape(n, win) ** 2).mean(axis=1) + 1e-20)
    return 20 * np.log10(e)


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("src")
    ap.add_argument("out")
    ap.add_argument("--report")
    a = ap.parse_args()
    sdir = os.path.join(a.src, "Samples")
    os.makedirs(a.out, exist_ok=True)

    # 1) Kaynak doğrulama listesi: kaynak deposundaki TÜM ses dosyaları (ileride 16 katman için)
    with open(os.path.join(a.out, "source_sha256.txt"), "w") as f:
        f.write(f"# {SOURCE_URL} @ {SOURCE_COMMIT}\n")
        for fn in sorted(os.listdir(sdir)):
            f.write(f"{sha256(os.path.join(sdir, fn))}  Samples/{fn}\n")

    lines = ["# ghost-music piano manifest v1",
             f"samplerate {SR}",
             f"source {SOURCE_URL} {SOURCE_COMMIT}"]
    report = []
    stats = []
    tot_bytes = 0
    head_frames_total = 0
    tail_frames_total = 0
    for li, (orig, lo, hi) in enumerate(LAYERS):
        lines.append(f"layer {li} {orig} {lo} {hi}")
    sid = 0
    for note in NOTES:
        root = midi_of(note)
        for li, (orig, lo, hi) in enumerate(LAYERS):
            fn = f"{note}v{orig}.flac"
            x = decode(os.path.join(sdir, fn))
            mono = x.mean(axis=1)
            peak = float(np.abs(x).max())
            thr = peak * 10 ** (-50 / 20)
            first = int(np.argmax(np.abs(x).max(axis=1) > thr))
            lead = max(0, first - SR // 1000)
            x = x[lead:]
            mono = mono[lead:]
            # doğal uzunluk; sona 50 ms sönüm
            fade = int(0.05 * SR)
            x[-fade:] *= np.linspace(1.0, 0.0, fade, dtype=np.float32)[:, None]
            e = env_db(mono, int(0.05 * SR))
            pk = e.max()
            at8 = e[int(8.0 / 0.05)] - pk if len(e) > int(8.0 / 0.05) else None
            # atak ses yüksekliği: kırpılmış başlangıçtan itibaren ilk 300 ms RMS
            rms1 = float(20 * np.log10(np.sqrt((mono[: int(0.3 * SR)] ** 2).mean()) + 1e-12))
            hf = int(HEAD_SEC * SR)
            head, tail = x[:hf], x[hf:]
            hname = f"{safe(note)}_v{orig}_h.flac"
            tname = f"{safe(note)}_v{orig}_t.flac" if len(tail) else "-"
            encode_flac16(head, os.path.join(a.out, hname))
            tot_bytes += os.path.getsize(os.path.join(a.out, hname))
            if len(tail):
                encode_flac16(tail, os.path.join(a.out, tname))
                tot_bytes += os.path.getsize(os.path.join(a.out, tname))
            head_frames_total += len(head)
            tail_frames_total += len(tail)
            # Salamander region eşlemesi: kayıt root-1 .. root+1 arasını çalar
            lines.append(f"sample {sid} {root} {root - 1} {root + 1} {li} 0 {hname} {tname} "
                         f"{len(head)} {len(tail)} {rms1:.2f} {lead}")
            stats.append((note, orig, len(x) / SR, at8, lead / SR * 1000, rms1))
            sid += 1
    # 2) Tuş bırakma (hammer) sesleri: rel1..rel88 -> MIDI 21..108, sadece C2..C7 aralığı + 1
    rel_bytes = 0
    lo_m, hi_m = midi_of("C2") - 1, midi_of("C7") + 1
    for k in range(1, 89):
        m = 20 + k
        if m < lo_m or m > hi_m:
            continue
        fn = f"rel{k}.flac"
        x = decode(os.path.join(sdir, fn))
        out = f"rel_{m}.flac"
        encode_flac16(x, os.path.join(a.out, out))
        rel_bytes += os.path.getsize(os.path.join(a.out, out))
        lines.append(f"release {m} {out} {len(x)}")
    with open(os.path.join(a.out, "manifest.txt"), "w") as f:
        f.write("\n".join(lines) + "\n")

    mb = 1 << 20
    summary = [
        "# Piyano asset raporu (otomatik üretildi)",
        "",
        f"Kaynak: {SOURCE_URL} @ `{SOURCE_COMMIT}`",
        "",
        f"* Örnek dosyaları (head+tail, 16-bit FLAC): **{tot_bytes / mb:.1f} MB**",
        f"* Tuş bırakma sesleri: **{rel_bytes / mb:.2f} MB**",
        f"* RAM'deki head'ler (16-bit stereo, {HEAD_SEC:.0f} sn): **{head_frames_total * 4 / mb:.1f} MB**",
        f"* Tail toplamı çözülmüş hâlde: {tail_frames_total * 4 / mb:.0f} MB (RAM'e alınmaz, APK içindeki FLAC'tan anlık çözülür; disk önbelleği yok)",
        f"* Baştaki sessizlik kırpması: ortanca {np.median([s[4] for s in stats]):.1f} ms, en fazla {max(s[4] for s in stats):.1f} ms",
        "",
        "## 8 saniye kesim testi",
        "Kaydın 8. saniyesindeki seviye (tepe seviyeye göre, 50 ms RMS). -40 dB'den yüksek değerler sessiz bir ortamda açıkça duyulur.",
        "",
        "| Nota | Uzunluk (sn, v8) | 8. sn seviyesi v1 / v8 / v16 (dB) |",
        "|---|---|---|",
    ]
    for note in NOTES:
        row = {s[1]: s for s in stats if s[0] == note}
        def f8(o):
            v = row[o][3]
            return "bitmiş" if v is None else f"{v:.0f}"
        summary.append(f"| {note} | {row[8][2]:.1f} | {f8(1)} / {f8(8)} / {f8(16)} |")
    audible = sum(1 for s in stats if s[3] is not None and s[3] > -40)
    summary += ["", f"8. saniyede hâlâ -40 dB'den yüksek olan kayıt sayısı: **{audible} / {len(stats)}**.",
                "Karar: 8 sn kesim uygulanmadı; kayıtlar doğal uzunluğunda (kaynağın bittiği yerde, ~-60 dB) bırakıldı.",
                "Kuyruklar APK içindeki FLAC dosyalarından çalma sırasında ayrı bir iş parçacığında çözülerek akıtılır;",
                "bu karar RAM kullanımını artırmaz (yalnızca 1 sn'lik head'ler RAM'de), yalnızca APK boyutunu etkiler."]
    text = "\n".join(summary) + "\n"
    if a.report:
        with open(a.report, "w") as f:
            f.write(text)
    print(text)


if __name__ == "__main__":
    sys.exit(main())
