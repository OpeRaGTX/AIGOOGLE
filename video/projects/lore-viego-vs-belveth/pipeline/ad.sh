#!/usr/bin/env bash
# Ad break: out/viego-vs-belveth.mp4 -> out/viego-vs-belveth-ad.mp4
#   bash pipeline/ad.sh [frame]   (default 644 = 21.47 s: after «…хлынул Чёрный туман.», caption gone, voice silent)
# The picture freezes on that frame for the length of the ad (inbox/ad/nzt_overlay_alpha_1.webm: VP9 with alpha,
# 1080x1920, 30 fps, 7.5 s, own sound). Its first ~2 s are a fake «loading» spinner over the sharp freeze (reads as a
# stalled video); when the mascot jumps in, the freeze blurs and darkens so the ad reads, and it all eases back over
# the last 0.3 s. The voice pauses for the break, the ad sound (loudnorm to the voice's -16 LUFS) plays instead.
set -euo pipefail
cd "$(dirname "$0")/.."
N=${1:-644}
AD=inbox/ad/nzt_overlay_alpha_1.webm
D=$(ffprobe -v error -show_entries format=duration -of csv=p=0 "$AD")
NF=$(python3 -c "print(round($D * 30))")                  # ad length in frames
T=$(python3 -c "print(f'{$N / 30:.6f}')")
END=$(python3 -c "print(f'{$NF / 30:.6f}')")
# k: 0 = sharp freeze, 1 = blurred + 40 % darker; in at 1.8–2.2 s (mascot), out over the last 0.3 s
K="clip((T-1.8)/0.4,0,1)*clip(($END-T)/0.3,0,1)"
ffmpeg -v error -y -i out/viego-vs-belveth.mp4 -c:v libvpx-vp9 -i "$AD" -filter_complex "
[0:v]split=3[v0][v1][v2];
[v0]trim=end_frame=$N,setpts=PTS-STARTPTS[a];
[v1]trim=start_frame=$N,setpts=PTS-STARTPTS[b];
[v2]trim=start_frame=$N:end_frame=$((N + 1)),setpts=PTS-STARTPTS,loop=loop=$((NF - 1)):size=1:start=0,setpts=N/30/TB,format=yuv420p,split[fs][fb];
[fb]gblur=sigma=14,colorchannelmixer=rr=0.6:gg=0.6:bb=0.6[fd];
[fs][fd]blend=all_expr='A*(1-$K)+B*$K'[frz];
[1:v]format=yuva420p,fade=t=out:st=$(python3 -c "print($END - 0.3)"):d=0.3:alpha=1,setpts=PTS-STARTPTS[ov];
[frz][ov]overlay=eof_action=pass:format=auto,trim=end_frame=$NF,format=yuv420p[mid];
[a][mid][b]concat=n=3:v=1:a=0[v];
[0:a]asplit[x0][x1];
[x0]atrim=end=$T,asetpts=PTS-STARTPTS[aa];
[x1]atrim=start=$T,asetpts=PTS-STARTPTS[ab];
[1:a]aresample=48000,loudnorm=I=-16:TP=-1.5:LRA=11,aresample=48000,aformat=channel_layouts=stereo,apad,atrim=end=$END,asetpts=PTS-STARTPTS[am];
[aa][am][ab]concat=n=3:v=0:a=1[a]" \
  -map "[v]" -map "[a]" -c:v libx264 -preset slow -crf 20 -profile:v high -level 4.2 -pix_fmt yuv420p \
  -color_range tv -colorspace bt709 -color_primaries bt709 -color_trc bt709 -r 30 \
  -c:a aac -b:a 192k -ar 48000 -movflags +faststart out/viego-vs-belveth-ad.mp4
echo "done: out/viego-vs-belveth-ad.mp4 (freeze at frame $N, ad $NF frames)"
