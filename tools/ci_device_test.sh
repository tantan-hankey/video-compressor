#!/bin/bash
# GitHub Actions の仮想スマホの中で動かすテスト
set -uo pipefail
cd "$(dirname "$0")/.."
result=0
gradle --no-daemon connectedDebugAndroidTest || result=1
adb logcat -d -s CompressTest:I VideoCompressor:W
python3 tools/ui_check.py app/build/outputs/apk/release/app-release.apk app/build/test-videos/wide_1080p60.mp4 screenshots || result=1
# 画面の写しを小さくして記録にも残す（ダウンロードできない環境から確かめるため。写っているのは模様だけの動画）
for f in screenshots/*.png; do
  echo "SHOT $(basename "$f") $(ffmpeg -loglevel error -i "$f" -vf scale=400:-1 -q:v 6 -f mjpeg - | base64 -w0)"
done
exit $result
