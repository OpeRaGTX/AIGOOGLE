#!/usr/bin/env bash
# Full build: npm run build -- belveth   (extra args go to remotion render)   -> out/viego-vs-belveth.mp4
# Copied from lore-aatrox-vs-mordekaiser: inbox voice + inbox Whisper word timings (NOTES fixes) -> EDL background ->
# living-picture stills 15/16 (as in lore-kayn-vs-viego) -> Remotion (captions, flashes, plates) -> mux voice. No music.
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p public/fonts out work
[ -f public/fonts/montserrat-cyrillic-900-normal.woff2 ] || {
  (cd work && npm pack @fontsource/montserrat --silent >/dev/null && tar xzf fontsource-montserrat-*.tgz)
  cp work/package/files/montserrat-{cyrillic,latin}-{800,900}-normal.woff2 public/fonts/; }
python3 pipeline/words.py                               # -> src/words.json, out/voice.wav
python3 pipeline/prep_clips.py                          # -> public/bg.mp4, src/edl.json
# living pictures 15/16: cover 941x1670 -> 1242x2208 (= 1080x1920 x1.15, room for the camera) + grade contrast +6 %, sat +5 %
source ../../tools/grade.sh
G=$(grade 1.06 1.05 1.0)
for n in 15 16; do
  [ -f public/$n.png ] || ffmpeg -v error -y -i inbox/$n.png -frames:v 1 \
    -vf "scale=1242:2208:force_original_aspect_ratio=increase:flags=lanczos,crop=1242:2208,$G,format=rgb24" public/$n.png
done
M=work/models/depth-anything-v2-small.onnx               # depth + flow/drift masks -> public/depth, maps, glow, clean
[ -f "$M" ] || { mkdir -p work/models && curl -sSfL -o "$M" https://huggingface.co/onnx-community/depth-anything-v2-small/resolve/main/onnx/model.onnx; }
python3 -c "import onnxruntime" 2>/dev/null || pip install --break-system-packages onnxruntime
[ -f public/clean/16.png ] || python3 pipeline/depth.py
(cd ../.. && node tools/render.mjs lore-viego-vs-belveth --comp viego-vs-belveth --out work/silent.mp4 --muted "$@")
# Remotion renders full-range BT.601 (yuvj420p); TikTok wants limited-range BT.709. zscale converts exactly, plain swscale
# shifts the colours by a few levels, so it is only the fallback for an ffmpeg built without zimg.
CONV="scale=in_range=pc:out_range=tv"
ffmpeg -hide_banner -filters 2>/dev/null | grep -q ' zscale ' && CONV="zscale=rangein=full:range=limited:matrixin=470bg:matrix=709"
ffmpeg -v error -y -i work/silent.mp4 -i out/voice.wav -map 0:v -map 1:a \
  -vf "$CONV,format=yuv420p" -c:v libx264 -preset slow -crf 22 -profile:v high -level 4.2 \
  -color_range tv -colorspace bt709 -color_primaries bt709 -color_trc bt709 -c:a aac -b:a 192k -movflags +faststart \
  out/viego-vs-belveth.mp4
echo "done: out/viego-vs-belveth.mp4"
# ad break (inbox/ad/*.webm, see pipeline/ad.sh) -> out/viego-vs-belveth-ad.mp4
[ -f inbox/ad/nzt_overlay_alpha_1.webm ] && bash pipeline/ad.sh
