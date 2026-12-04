"""Lore-battle brief (md + html) from a JSON spec.
Usage: python3 brief_build.py spec.json  -> writes <project>/brief.md and brief.html
spec: {"project": "video/projects/lore-x-vs-y", "title": "...", "header": "markdown before shots (decisions etc.)",
       "narration": "text", "after_narration": "markdown", "shots": [["00","фраза",4,"image scene","veo motion"], ...],
       "footer": "markdown (publication)"}"""
import json, sys, subprocess, os
P = ("Detailed 16-bit pixel art, clearly visible square pixels, retro game sprite style with dithering, cinematic lighting, "
     "dark fantasy, rich colors, vertical 9:16, no text, no watermark, no blood or gore, no smooth anime or painterly rendering, "
     "keep character designs from my reference images but redraw them in pixel art. Scene: ")
V = ("Animate this pixel-art image. Keep the exact 16-bit pixel-art look with crisp visible pixels, no smoothing, no realistic or "
     "anime re-rendering; keep characters, faces and composition, no morphing, no new characters, no text, no gore, smooth "
     "cinematic motion, vertical 9:16. Motion: ")
CSS = """<style>body{font-family:system-ui,sans-serif;max-width:820px;margin:0 auto;padding:16px;line-height:1.5;background:#fff;color:#111}
pre{background:#f3f3f6;padding:10px;border-radius:8px;white-space:pre-wrap;word-break:break-word;position:relative}
table{border-collapse:collapse;width:100%;font-size:14px}td,th{border:1px solid #ddd;padding:4px 6px}
button.cp{position:absolute;top:6px;right:6px;font-size:12px}
@media (prefers-color-scheme:dark){body{background:#111;color:#eee}pre{background:#222}td,th{border-color:#444}}</style>
<script>document.addEventListener('DOMContentLoaded',()=>{document.querySelectorAll('pre').forEach(p=>{const b=document.createElement('button');b.className='cp';b.textContent='Копировать';b.onclick=()=>{navigator.clipboard.writeText(p.innerText.replace(/Копировать$/,'').trim());b.textContent='✓'};p.appendChild(b)})})</script>"""
s = json.load(open(sys.argv[1])); S = s["shots"]; tot = sum(x[2] for x in S)
o = [s["header"].replace("{TOTAL}", str(tot)), "", "## Озвучка", "```", s["narration"].strip(), "```", s.get("after_narration", ""),
     "", "## Кадры", "| # | Фраза | Veo |", "|---|---|---|"]
o += [f"| {n} | {f} | {d} с |" for n, f, d, _, _ in S]
o.append("\n## Промпты ChatGPT (копируй целиком)")
o += [f"**{n}**\n```\n{P}{p}\n```" for n, _, _, p, _ in S]
o.append("\n## Промпты Veo (вставляй вместе с картинкой)")
o += [f"**{n} · {d} с**\n```\n{V}{v}\n```" for n, _, d, _, v in S]
o.append(s.get("footer", ""))
md = os.path.join(s["project"], "brief.md"); html = os.path.join(s["project"], "brief.html")
open(md, "w").write("\n".join(o))
subprocess.run(["pandoc", md, "-s", "--metadata", f"title={s['title']}", "-c", "x", "-o", html], check=True)
h = open(html).read().replace('<link rel="stylesheet" href="x" />', CSS); open(html, "w").write(h)
print(md, html, "veo total", tot)
