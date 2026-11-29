#!/usr/bin/env python3
"""JUnit XML sonuçlarını GitHub açıklamalarına çevirir ve özet yazar."""
import glob, sys, xml.etree.ElementTree as ET
tot = fail = 0
for p in glob.glob(sys.argv[1] + "/**/TEST-*.xml", recursive=True):
    r = ET.parse(p).getroot()
    for tc in r.iter("testcase"):
        tot += 1
        for tag in ("failure", "error"):
            e = tc.find(tag)
            if e is not None:
                fail += 1
                msg = (e.get("message") or e.text or "").strip().splitlines()[0][:300]
                print(f"::error title=Birim testi kaldı::{tc.get('classname')}.{tc.get('name')}: {msg}")
print(f"::notice title=Kotlin birim testleri::{tot - fail}/{tot} geçti")
