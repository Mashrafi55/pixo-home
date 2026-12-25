#!/usr/bin/env bash
# Counts real frames on the screen: bash tools/smooth.sh "label" "adb shell commands to run". Needs ANDROID_SERIAL.
source ~/android-dev/env.sh
adb shell "dumpsys SurfaceFlinger --timestats -clear -enable >/dev/null; $2; dumpsys SurfaceFlinger --timestats -dump -maxlayers 40; dumpsys SurfaceFlinger --timestats -disable >/dev/null" > /tmp/pixo-frames.txt 2>/dev/null || true
python3 - "$1" <<'P'
import re,sys
t=open('/tmp/pixo-frames.txt').read(); best=None
for b in re.split(r'\n(?=layerName = |uid = )',t):
    if 'retrolauncher' not in b.split('\n')[0]+b[:400] or 'HomeActivity' not in b[:400]: continue
    n=int((re.search(r'totalFrames = (\d+)',b) or [0,0])[1])
    if best is None or n>best[0]: best=(n,b)
if not best: print(sys.argv[1],'| no frames'); sys.exit()
n,b=best; m=re.search(r'present2present histogram is as below:\n(.*)',b)
h=[(int(a),int(c)) for a,c in re.findall(r'(\d+)ms=(\d+)',m[1])] if m else []
s={k:sum(c for a,c in h if lo<=a<hi) for k,lo,hi in(('<=13ms',0,14),('14-20',14,21),('21-34',21,35),('35-100',35,101))}
fps=re.search(r'averageFPS = ([\d.]+)',b); j=re.search(r'jankyFrames = (\d+)',b) or re.search(r'appDeadlineMissedJankyFrames = (\d+)',b)
print(f"{sys.argv[1]:26s}| frames {n} | gaps {s} | app-late {re.search(r'appDeadlineMissedJankyFrames = (.d*)',b) and re.search(r'appDeadlineMissedJankyFrames = ([0-9]+)',b)[1]}")
P
