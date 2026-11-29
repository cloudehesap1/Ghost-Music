#!/usr/bin/env bash
# Gradle/derleyici hatalarını GitHub Actions açıklamalarına (annotation) çevirir.
log="$1"
[ -f "$log" ] || exit 0
n=0
# Kotlin: "e: file:///.../X.kt:12:5 mesaj"
grep -E '^e: ' "$log" | head -40 | while IFS= read -r line; do
  f=$(echo "$line" | sed -E 's#^e: (file://)?([^:]+):([0-9]+):([0-9]+) (.*)#\2#')
  l=$(echo "$line" | sed -E 's#^e: (file://)?([^:]+):([0-9]+):([0-9]+) (.*)#\3#')
  m=$(echo "$line" | sed -E 's#^e: (file://)?([^:]+):([0-9]+):([0-9]+) (.*)#\5#')
  f=${f#"$GITHUB_WORKSPACE/"}
  echo "::error file=$f,line=$l::$m"
done
# C/C++ (clang): "path:12:5: error: mesaj"
grep -E ':[0-9]+:[0-9]+: (fatal )?error: ' "$log" | head -30 | while IFS= read -r line; do
  f=$(echo "$line" | sed -E 's#^(.*):([0-9]+):([0-9]+): (fatal )?error: (.*)#\1#')
  l=$(echo "$line" | sed -E 's#^(.*):([0-9]+):([0-9]+): (fatal )?error: (.*)#\2#')
  m=$(echo "$line" | sed -E 's#^(.*):([0-9]+):([0-9]+): (fatal )?error: (.*)#\5#')
  f=${f#"$GITHUB_WORKSPACE/"}
  echo "::error file=$f,line=$l::$m"
done
# Gradle genel hataları
grep -E '^\* What went wrong:' -A 6 "$log" | grep -vE '^\* What went wrong:|^--$|^\s*$' | head -12 | while IFS= read -r line; do
  echo "::error::gradle: $line"
done
grep -E 'Could not (find|resolve) ' "$log" | sort -u | head -10 | while IFS= read -r line; do
  echo "::error::$line"
done
exit 0
