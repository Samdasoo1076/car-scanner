#!/usr/bin/env python3
"""Render-check the map HTML from TripMapDialog.kt without a device.

Extracts the real template + script from the Kotlin source, fills it with sample
data exactly as the Kotlin code does, then runs it in QuickJS against a stub
canvas that records what would be painted.
"""
import json
import math
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / "app/src/main/java/com/leejimin/carscanner/ui/TripMapDialog.kt"

text = SRC.read_text()
start = text.index('val HTML = """') + len('val HTML = """')
end = text.index('"""', start)
template = text[start:end].replace("${'$'}", "$")

BANDS = [
    (0.0, 20.0, "#F87171"),
    (20.0, 40.0, "#FB923C"),
    (40.0, 60.0, "#FBBF24"),
    (60.0, 80.0, "#34D399"),
    (80.0, 1e9, "#38BDF8"),
]

# 가락동 → 잠실 모양의 샘플 경로, 속도는 정지→60→100→정지로 흔든다.
waypoints = [
    (37.49300, 127.11800), (37.49760, 127.11610), (37.50040, 127.11350),
    (37.50420, 127.11120), (37.50680, 127.10750), (37.50940, 127.10410),
    (37.51120, 127.10190), (37.51330, 127.10030),
]
points = []
for i in range(len(waypoints) - 1):
    a, b = waypoints[i], waypoints[i + 1]
    for k in range(10):
        t = k / 10.0
        lat = a[0] + (b[0] - a[0]) * t
        lon = a[1] + (b[1] - a[1]) * t
        # 0..110 km/h 를 오가는 속도 곡선 (다섯 단계 색을 모두 만든다)
        phase = (i * 10 + k) / 79.0 * math.pi * 2
        speed = max(0.0, 55.0 + 55.0 * math.sin(phase))
        points.append((lat, lon, speed))
points.append((waypoints[-1][0], waypoints[-1][1], 0.0))

path = ",".join("[%.6f,%.6f,%.1f]" % p for p in points)
bands = ",".join("[%.1f,%s,\"%s\"]" % (b[0], "1e9" if b[1] > 1e8 else "%.1f" % b[1], b[2]) for b in BANDS)

html = (template
        .replace("$START_LAT", "%.6f" % points[0][0])
        .replace("$START_LON", "%.6f" % points[0][1])
        .replace("$END_LAT", "%.6f" % points[-1][0])
        .replace("$END_LON", "%.6f" % points[-1][1])
        .replace("$START_LABEL", '"출발"')
        .replace("$END_LABEL", '"도착"')
        .replace("$PATH", path)
        .replace("$BANDS", bands)
        .replace("$DARK", "true")
        .replace("$BG", '"#0A0C10"')
        .replace("$TEXT", '"#F4F6F9"')
        .replace("$DIM", '"#9AA4B2"')
        .replace("$GRID", '"#22FFFFFF"')
        .replace("$START", '"#34D399"')
        .replace("$END", '"#F87171"'))

leftover = [m for m in re.findall(r"\$[A-Z_]+", html)]
assert not leftover, "치환 안 된 자리표시자: %s" % leftover

script = html.split("<script>", 1)[1].split("</script>", 1)[0]
(ROOT / "build/map-sample.html").write_text(html)

PREAMBLE = r"""
var __calls = { lineTo: 0, arc: 0, drawImage: 0, fillText: 0, stroke: 0, fillRect: 0 };
var __colors = {};
var __texts = [];
function Ctx() {}
Ctx.prototype = {
  setTransform: function () {}, clearRect: function () {}, fillRect: function () { __calls.fillRect++; },
  beginPath: function () {}, moveTo: function () {}, closePath: function () {},
  lineTo: function () { __calls.lineTo++; },
  stroke: function () { __calls.stroke++; if (this.strokeStyle) __colors[this.strokeStyle] = 1; },
  arc: function () { __calls.arc++; },
  fill: function () { if (this.fillStyle) __colors[this.fillStyle] = 1; },
  drawImage: function () { __calls.drawImage++; },
  fillText: function (t) { __calls.fillText++; __texts.push(String(t)); },
  measureText: function (t) { return { width: String(t).length * 6 }; }
};
var __ctx = new Ctx();
var canvas = {
  clientWidth: 390, clientHeight: 600, width: 0, height: 0,
  getContext: function () { return __ctx; }
};
var document = { getElementById: function () { return canvas; } };
var window = { devicePixelRatio: 3, innerWidth: 390, innerHeight: 600, addEventListener: function () {} };
var __raf = [];
function requestAnimationFrame(fn) { __raf.push(fn); return __raf.length; }
var __timeouts = [];
function setTimeout(fn, ms) { __timeouts.push(fn); return __timeouts.length; }
var __tilesFail = false;
function Image() { this.complete = false; this.naturalWidth = 0; }
Object.defineProperty(Image.prototype, 'src', {
  set: function (v) {
    this._src = v;
    if (__tilesFail) { if (this.onerror) this.onerror(); }
    else { this.complete = true; this.naturalWidth = 256; if (this.onload) this.onload(); }
  },
  get: function () { return this._src; }
});
"""

PROBE = r"""
(function () {
  var minX = 1e9, maxX = -1e9, minY = 1e9, maxY = -1e9;
  for (var i = 0; i < PATH.length; i++) {
    var p = screen(PATH[i][0], PATH[i][1]);
    if (p.x < minX) minX = p.x; if (p.x > maxX) maxX = p.x;
    if (p.y < minY) minY = p.y; if (p.y > maxY) maxY = p.y;
  }
  return JSON.stringify({
    zoom: Z, w: W, h: H,
    minX: Math.round(minX), maxX: Math.round(maxX),
    minY: Math.round(minY), maxY: Math.round(maxY),
    lineTo: __calls.lineTo, strokes: __calls.stroke, arcs: __calls.arc,
    images: __calls.drawImage, texts: __calls.fillText,
    colors: Object.keys(__colors),
    labels: __texts,
    offline: offline, loaded: loaded, failed: failed
  });
})()
"""

import quickjs

ctx = quickjs.Context()
ctx.eval(PREAMBLE)
ctx.eval(script)
online = json.loads(ctx.eval(PROBE))

# 오프라인: 타일 요청이 모두 실패한 경우에도 경로가 그려지고 안내가 뜬다.
ctx2 = quickjs.Context()
ctx2.eval(PREAMBLE)
ctx2.eval("__tilesFail = true;")
ctx2.eval(script)
ctx2.eval("__timeouts.forEach(function (f) { f(); });")
# 실제 브라우저에서는 requestAnimationFrame이 다음 프레임에 draw()를 부른다.
ctx2.eval("while (__raf.length) { var f = __raf.shift(); f(); }")
offline = json.loads(ctx2.eval(PROBE))

print("ONLINE ", json.dumps(online, ensure_ascii=False))
print("OFFLINE", json.dumps(offline, ensure_ascii=False))

problems = []
if not (10 <= online["zoom"] <= 17):
    problems.append("zoom 범위 이상: %s" % online["zoom"])
if online["minX"] < -1 or online["maxX"] > online["w"] + 1 or online["minY"] < -1 or online["maxY"] > online["h"] + 1:
    problems.append("경로가 화면 밖으로 나감: %s" % online)
if online["lineTo"] < len(points) - 1:
    problems.append("선분이 부족함: %s < %s" % (online["lineTo"], len(points) - 1))
if online["images"] <= 0:
    problems.append("타일이 하나도 안 그려짐")
if online["arcs"] < 4:
    problems.append("출발/도착 핀이 부족함: %s" % online["arcs"])
for _, _, color in BANDS:
    if color not in [c.upper() for c in online["colors"]]:
        problems.append("속도 색 %s 가 안 쓰임" % color)
if "출발" not in online["labels"] or "도착" not in online["labels"]:
    problems.append("핀 라벨 없음: %s" % online["labels"])
if not offline["offline"]:
    problems.append("오프라인 폴백이 켜지지 않음")
if offline["lineTo"] < len(points) - 1:
    problems.append("오프라인에서도 경로는 그려져야 함")
if not any("격자" in t for t in offline["labels"]):
    problems.append("오프라인 안내 문구 없음: %s" % offline["labels"])

print("problems:", problems if problems else "none")
sys.exit(1 if problems else 0)
