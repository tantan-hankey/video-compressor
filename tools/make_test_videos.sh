#!/bin/bash
# テスト用の動画（模様と音だけ）をその場で作る。できた動画はリポジトリには入れない
set -euo pipefail
OUT="$(cd "$(dirname "$0")/.." && pwd)/app/build/test-videos"
mkdir -p "$OUT"
cd "$OUT"
ff() { ffmpeg -hide_banner -loglevel error -y "$@"; }

# 横向き 1080p 60fps、音あり、データ量が多め
ff -f lavfi -i "testsrc2=s=1920x1080:r=60:d=2" -f lavfi -i "sine=440:r=48000:d=2" \
  -c:v libx264 -preset ultrafast -pix_fmt yuv420p -b:v 40M -minrate 40M -maxrate 40M -bufsize 40M -x264-params nal-hrd=cbr \
  -c:a aac -b:a 128k -shortest wide_1080p60.mp4

# 縦持ちで撮った動画と同じ作り（中身は横向きで、「90度回して見せる」という印つき）
ff -f lavfi -i "testsrc2=s=1920x1080:r=30:d=2" -f lavfi -i "sine=440:r=48000:d=2" \
  -c:v libx264 -preset ultrafast -pix_fmt yuv420p -b:v 20M -c:a aac -b:a 128k -shortest tmp.mp4
ff -display_rotation 90 -i tmp.mp4 -c copy tall_1080p30.mp4
rm tmp.mp4

# 小さくて音の無い動画
ff -f lavfi -i "testsrc2=s=640x360:r=30:d=2" -c:v libx264 -pix_fmt yuv420p -b:v 3M small_noaudio.mp4

# HDR（HLG、10ビット）。左半分が赤、右半分が灰色で、少しざらつきを足す
ff -f lavfi -i "color=0xC02020:s=640x720:r=30:d=1[l];color=0x808080:s=640x720:r=30:d=1[r];[l][r]hstack,format=gbrp10le,scale=out_color_matrix=bt2020:out_range=tv,format=yuv420p10le,noise=alls=6:allf=t" -c:v libx265 -preset ultrafast -pix_fmt yuv420p10le -b:v 10M -tag:v hvc1 \
  -color_primaries bt2020 -color_trc arib-std-b67 -colorspace bt2020nc \
  -x265-params "log-level=error:colorprim=bt2020:transfer=arib-std-b67:colormatrix=bt2020nc" hdr_hlg.mp4

# 色くらべ用（赤・緑・青・肌色の帯）。スマホによって色の決まり（規格）が違うので、種類ごとに作る
colors() { # 名前 行列 範囲 ffmpegの色の印
  ff -f lavfi -i "color=0xC83232:s=320x720:r=30:d=1[a];color=0x32A050:s=320x720:r=30:d=1[b];color=0x3246C8:s=320x720:r=30:d=1[c];color=0xE0AC8A:s=320x720:r=30:d=1[d];[a][b][c][d]hstack=4,format=gbrp,scale=out_color_matrix=$2:out_range=$3,format=$4,noise=alls=4:allf=t" \
    -c:v libx264 -preset ultrafast -b:v 12M "${@:5}" "$1"
}
colors color_709.mp4 bt709 tv yuv420p -color_primaries bt709 -color_trc bt709 -colorspace bt709 -color_range tv
colors color_601.mp4 bt601 tv yuv420p -color_primaries smpte170m -color_trc smpte170m -colorspace smpte170m -color_range tv
colors color_601_full.mp4 bt601 pc yuvj420p -color_primaries smpte170m -color_trc smpte170m -colorspace smpte170m -color_range pc

# 途中でちぎれた、壊れた動画
head -c 200000 wide_1080p60.mp4 > broken.mp4
ls -la
