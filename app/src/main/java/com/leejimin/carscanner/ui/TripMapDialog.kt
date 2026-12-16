package com.leejimin.carscanner.ui

import android.annotation.SuppressLint
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView
import com.leejimin.carscanner.core.TripFormat
import com.leejimin.carscanner.core.TripPath
import com.leejimin.carscanner.core.TripPoint
import com.leejimin.carscanner.core.TripRecord
import com.leejimin.carscanner.core.TripSpeeds
import com.leejimin.carscanner.core.TripStore
import java.util.Locale

/**
 * 주행 기록을 누르면 열리는 경로 지도(전체 화면).
 *
 * 외부 SDK·API 키 없이 `WebView` + 내장 HTML/Canvas로 그린다.
 * - 배경: OpenStreetMap 타일(CARTO Dark Matter / Positron)을 온라인일 때만 불러오고,
 *   오프라인이어도 격자 위에 경로가 그대로 보인다.
 * - 경로: 연속 두 점 사이 구간마다 그 구간 속도(두 점 평균)에 맞는 색으로 선을 긋고,
 *   아래에 5단계 속도 범례를 둔다.
 * - 출발(초록) / 도착(빨강) 핀과 상단 요약(출발지 → 도착지, 시각, 거리, 최고 속도, 평균 연비).
 */
class TripMapDialog(private val host: MainActivity) {

    private var web: WebView? = null
    private var dialog: Dialog? = null

    fun show(record: TripRecord, points: List<TripPoint>, onChanged: () -> Unit) {
        val column = VStack(host).apply {
            setBackgroundColor(Palette.BG)
            systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        }
        column.addView(buildBar(record, onChanged))
        column.addView(host.hairline())
        column.addView(buildSummary(record), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        column.addView(host.hairline())

        if (points.size >= 2) {
            val view = buildWebView()
            web = view
            column.addView(view, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            ))
            view.loadDataWithBaseURL(BASE_URL, html(points), "text/html", "utf-8", null)
        } else {
            column.addView(buildNoPathNotice(record), LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            ))
        }

        column.addView(host.hairline())
        column.addView(buildLegend())

        val created = Dialog(host).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(column)
            window?.let { window ->
                window.setBackgroundDrawable(ColorDrawable(Palette.BG))
                window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
                window.setDimAmount(0.9f)
                window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
                window.statusBarColor = Palette.BG
                window.navigationBarColor = Palette.BG
            }
            setOnDismissListener {
                disposeWeb()
                dialog = null
            }
        }
        dialog = created
        created.show()
        created.window?.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
    }

    fun dismiss() {
        dialog?.dismiss()
    }

    // ------------------------------------------------------------------ 상단

    private fun buildBar(record: TripRecord, onChanged: () -> Unit): LinearLayout {
        val row = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(host.dp(16f), host.dp(12f), host.dp(12f), host.dp(12f))
        }
        row.addView(host.label("닫기", 13f, Palette.ACCENT, bold = true).apply {
            isClickable = true
            setPadding(0, host.dp(4f), host.dp(12f), host.dp(4f))
            setOnClickListener { dismiss() }
        })
        row.addView(host.label("주행 경로", 15f, Palette.TEXT, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                gravity = Gravity.CENTER
            })
        val delete = host.label("삭제", 13f, Palette.RED, bold = true).apply {
            isClickable = true
            setPadding(host.dp(12f), host.dp(4f), 0, host.dp(4f))
            setOnClickListener {
                host.confirmDialog(
                    "주행 기록 삭제",
                    "이 주행 기록과 경로를 이 기기에서 지웁니다(가계부에 저장된 기록은 그대로).",
                    "지우기"
                ) {
                    runCatching { TripStore(host).delete(record.startedAtMs) }
                    onChanged()
                    dismiss()
                }
            }
        }
        row.addView(delete)
        return row
    }

    private fun buildSummary(record: TripRecord): LinearLayout {
        val column = VStack(host).apply {
            setPadding(host.dp(16f), host.dp(14f), host.dp(16f), host.dp(14f))
        }
        column.addView(host.label(record.title, 19f, Palette.TEXT, bold = true))
        column.addView(host.label(
            TripFormat.range(record.startedAtMs, record.endedAtMs),
            12f,
            Palette.DIM
        ).apply { setPadding(0, host.dp(5f), 0, 0) })
        val metrics = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, host.dp(10f), 0, 0)
        }
        metrics.addView(metric("거리", "%.1f".format(record.distanceKm), "km"), LinearLayout.LayoutParams(0, -2, 1f))
        metrics.addView(metric("최고", record.maxSpeedKmh?.let { "%.0f".format(it) } ?: "—", "km/h"), LinearLayout.LayoutParams(0, -2, 1f))
        metrics.addView(metric("평균 연비", record.avgFuelKmL?.let { "%.1f".format(it) } ?: "—", if (record.avgFuelKmL != null) "km/L" else ""), LinearLayout.LayoutParams(0, -2, 1f))
        column.addView(metrics)
        if (record.demo) {
            column.addView(host.label(
                "데모 주행입니다 — 실제 차량 주행이 아니라 앱 확인용 가상 경로(가락동 → 잠실)입니다.",
                11f,
                Palette.AMBER
            ).apply { setPadding(0, host.dp(10f), 0, 0) })
        }
        return column
    }

    private fun metric(name: String, value: String, unit: String): LinearLayout {
        val column = VStack(host)
        column.addView(host.label(name, 11f, Palette.MUTED))
        val line = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            setPadding(0, host.dp(3f), 0, 0)
        }
        line.addView(host.label(value, 18f, Palette.TEXT, bold = true))
        if (unit.isNotBlank()) {
            line.addView(host.label(unit, 11f, Palette.MUTED).apply { setPadding(host.dp(3f), 0, 0, host.dp(2f)) })
        }
        column.addView(line)
        return column
    }

    private fun buildNoPathNotice(record: TripRecord): LinearLayout {
        val column = VStack(host).apply {
            gravity = Gravity.CENTER
            setPadding(host.dp(24f), host.dp(24f), host.dp(24f), host.dp(24f))
        }
        column.addView(host.label("경로가 남아 있지 않습니다", 15f, Palette.TEXT, bold = true).apply {
            gravity = Gravity.CENTER
        })
        val message = if (record.demo) {
            "데모 주행이 너무 짧았거나 위치를 받지 못했습니다. 데모를 조금 더 길게 해 보세요."
        } else {
            "1.2.0까지의 기록이거나, 주행 중 위치 권한이 없어 좌표를 받지 못한 기록입니다. 출발·도착 요약만 보여 줍니다."
        }
        column.addView(host.label(message, 12f, Palette.DIM).apply {
            gravity = Gravity.CENTER
            setPadding(0, host.dp(8f), 0, 0)
        })
        return column
    }

    private fun buildLegend(): LinearLayout {
        val row = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(host.dp(16f), host.dp(10f), host.dp(16f), host.dp(12f))
        }
        row.addView(host.label("속도", 11f, Palette.MUTED).apply { setPadding(0, 0, host.dp(10f), 0) })
        for (band in TripSpeeds.legend()) {
            val chip = LinearLayout(host).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            chip.addView(View(host).apply {
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(band.color)
                }
                layoutParams = LinearLayout.LayoutParams(host.dp(8f), host.dp(8f))
            })
            chip.addView(host.label(band.label, 11f, Palette.DIM).apply { setPadding(host.dp(4f), 0, 0, 0) })
            row.addView(chip, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        return row
    }

    // ------------------------------------------------------------------ WebView

    @SuppressLint("SetJavaScriptEnabled")
    private fun buildWebView(): WebView {
        val view = WebView(host)
        view.setBackgroundColor(Palette.BG)
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = false
            allowFileAccess = false
            allowContentAccess = false
            loadsImagesAutomatically = true
            cacheMode = WebSettings.LOAD_DEFAULT
            mediaPlaybackRequiresUserGesture = true
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
        }
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = true

            @Deprecated("Deprecated in Java")
            override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean = true
        }
        view.isClickable = true
        return view
    }

    /** 닫을 때 WebView가 화면·스레드를 붙잡지 않게 정리한다(메모리 누수 방지). */
    private fun disposeWeb() {
        val view = web ?: return
        web = null
        runCatching {
            view.stopLoading()
            view.loadUrl("about:blank")
            view.clearHistory()
            view.removeAllViews()
            (view.parent as? ViewGroup)?.removeView(view)
            view.destroy()
        }
    }

    // ------------------------------------------------------------------ HTML/Canvas

    private fun html(points: List<TripPoint>): String {
        val drawn = TripPath.decimate(points, 1_500)
        val path = StringBuilder()
        for ((index, point) in drawn.withIndex()) {
            if (index > 0) path.append(',')
            path.append('[')
                .append(num(point.lat, 6)).append(',')
                .append(num(point.lon, 6)).append(',')
                .append(num(point.speedKmh, 1)).append(']')
        }
        val bands = StringBuilder()
        for ((index, band) in TripSpeeds.legend().withIndex()) {
            if (index > 0) bands.append(',')
            bands.append('[').append(num(band.fromKmh, 1)).append(',')
                .append(if (band.toKmh >= Double.MAX_VALUE / 2) "1e9" else num(band.toKmh, 1)).append(',')
                .append(quad(band.color)).append(']')
        }
        val start = drawn.firstOrNull()
        val end = drawn.lastOrNull()
        return HTML
            .replace("\$START_LAT", num(start?.lat ?: 0.0, 6))
            .replace("\$START_LON", num(start?.lon ?: 0.0, 6))
            .replace("\$END_LAT", num(end?.lat ?: 0.0, 6))
            .replace("\$END_LON", num(end?.lon ?: 0.0, 6))
            .replace("\$START_LABEL", js("출발"))
            .replace("\$END_LABEL", js("도착"))
            .replace("\$PATH", path.toString())
            .replace("\$BANDS", bands.toString())
            .replace("\$DARK", if (Palette.dark) "true" else "false")
            .replace("\$BG", quad(Palette.BG))
            .replace("\$TEXT", quad(Palette.TEXT))
            .replace("\$DIM", quad(Palette.DIM))
            .replace("\$GRID", quad(if (Palette.dark) 0x22FFFFFF else 0x14000000))
            .replace("\$START", quad(Palette.GREEN))
            .replace("\$END", quad(Palette.RED))
    }

    private fun num(value: Double, digits: Int): String =
        String.format(Locale.US, "%.${digits}f", if (value.isFinite()) value else 0.0)

    /** 0xAARRGGBB → "#RRGGBB" (Canvas). */
    private fun quad(color: Int): String = String.format(Locale.US, "\"#%06X\"", color and 0x00FFFFFF)

    /** HTML/JS 문자열 안전하게 넣기. */
    private fun js(text: String): String = "\"" + text
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("<", "\\u003C")
        .replace(">", "\\u003E")
        .replace("\n", "\\n") + "\""

    private companion object {
        const val BASE_URL = "https://basemaps.cartocdn.com/"

        /**
         * 내장 지도. 타일은 CARTO(OpenStreetMap 데이터)에서 받아 그리고, 못 받으면 격자 위에
         * 경로만 그린다. 속도 색은 Kotlin의 [TripSpeeds] 범례를 그대로 받아 쓴다(한 곳에서만 정한다).
         */
        val HTML = """
<!doctype html>
<html><head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1, user-scalable=no">
<style>
  html, body { margin:0; padding:0; height:100%; background:${'$'}BG; overflow:hidden; }
  #map { position:fixed; left:0; top:0; width:100%; height:100%; display:block; touch-action:none; }
</style>
</head>
<body>
<canvas id="map"></canvas>
<script>
var PATH = [${'$'}PATH];
var BANDS = [${'$'}BANDS];
var DARK = ${'$'}DARK;
var COLORS = { bg:${'$'}BG, text:${'$'}TEXT, dim:${'$'}DIM, grid:${'$'}GRID, start:${'$'}START, end:${'$'}END };
var START = [${'$'}START_LAT, ${'$'}START_LON];
var END = [${'$'}END_LAT, ${'$'}END_LON];
var START_LABEL = ${'$'}START_LABEL;
var END_LABEL = ${'$'}END_LABEL;

var canvas = document.getElementById('map');
var ctx = canvas.getContext('2d');
var W = 0, H = 0, DPR = 1;
var Z = 15, ORIGIN = { x: 0, y: 0 };
var TILE = 256;
var tiles = {};
var loaded = 0, failed = 0, offline = false;
var raf = 0;

function schedule() {
  if (raf) return;
  raf = requestAnimationFrame(function () { raf = 0; draw(); });
}

function resize() {
  DPR = window.devicePixelRatio || 1;
  W = canvas.clientWidth || window.innerWidth;
  H = canvas.clientHeight || window.innerHeight;
  canvas.width = Math.max(1, Math.round(W * DPR));
  canvas.height = Math.max(1, Math.round(H * DPR));
  ctx.setTransform(DPR, 0, 0, DPR, 0, 0);
  fit();
  draw();
}

function project(lat, lon, z) {
  var scale = TILE * Math.pow(2, z);
  var x = (lon + 180) / 360 * scale;
  var s = Math.max(-0.9999, Math.min(0.9999, Math.sin(lat * Math.PI / 180)));
  var y = (0.5 - Math.log((1 + s) / (1 - s)) / (4 * Math.PI)) * scale;
  return { x: x, y: y };
}

function points() {
  if (PATH.length) return PATH;
  if (START[0] || START[1]) return [START];
  return [];
}

function fit() {
  var p = points();
  if (!p.length) return;
  var minLat = 90, maxLat = -90, minLon = 180, maxLon = -180;
  for (var i = 0; i < p.length; i++) {
    if (p[i][0] < minLat) minLat = p[i][0];
    if (p[i][0] > maxLat) maxLat = p[i][0];
    if (p[i][1] < minLon) minLon = p[i][1];
    if (p[i][1] > maxLon) maxLon = p[i][1];
  }
  var pad = 46;
  Z = 9;
  for (var z = 17; z >= 9; z--) {
    var a = project(maxLat, minLon, z);
    var b = project(minLat, maxLon, z);
    if ((b.x - a.x) <= (W - pad * 2) && (b.y - a.y) <= (H - pad * 2)) { Z = z; break; }
  }
  var top = project(maxLat, minLon, Z);
  var bottom = project(minLat, maxLon, Z);
  ORIGIN = { x: (top.x + bottom.x) / 2 - W / 2, y: (top.y + bottom.y) / 2 - H / 2 };
}

function screen(lat, lon) {
  var p = project(lat, lon, Z);
  return { x: p.x - ORIGIN.x, y: p.y - ORIGIN.y };
}

function drawGrid() {
  ctx.fillStyle = COLORS.bg;
  ctx.fillRect(0, 0, W, H);
  var step = 64;
  ctx.strokeStyle = COLORS.grid;
  ctx.lineWidth = 1;
  ctx.beginPath();
  var ox = ((-ORIGIN.x % step) + step) % step;
  var oy = ((-ORIGIN.y % step) + step) % step;
  for (var x = ox; x < W; x += step) { ctx.moveTo(x, 0); ctx.lineTo(x, H); }
  for (var y = oy; y < H; y += step) { ctx.moveTo(0, y); ctx.lineTo(W, y); }
  ctx.stroke();
}

function tileUrl(x, y) {
  var sub = ['a', 'b', 'c'][Math.abs(x + y) % 3];
  var style = DARK ? 'dark_all' : 'light_all';
  return 'https://' + sub + '.basemaps.cartocdn.com/' + style + '/' + Z + '/' + x + '/' + y + '.png';
}

function drawTiles() {
  if (offline || Z < 9) return;
  var x0 = Math.floor(ORIGIN.x / TILE), x1 = Math.floor((ORIGIN.x + W) / TILE);
  var y0 = Math.floor(ORIGIN.y / TILE), y1 = Math.floor((ORIGIN.y + H) / TILE);
  var max = Math.pow(2, Z);
  for (var x = x0; x <= x1; x++) {
    for (var y = y0; y <= y1; y++) {
      if (y < 0 || y >= max) continue;
      var wx = ((x % max) + max) % max;
      var key = Z + '/' + wx + '/' + y;
      var img = tiles[key];
      if (!img) {
        img = new Image();
        img.onload = function () { loaded++; schedule(); };
        img.onerror = function () { failed++; schedule(); };
        img.src = tileUrl(wx, y);
        tiles[key] = img;
      }
      if (img.complete && img.naturalWidth > 0) {
        ctx.globalAlpha = DARK ? 0.94 : 1;
        ctx.drawImage(img, x * TILE - ORIGIN.x, y * TILE - ORIGIN.y, TILE, TILE);
        ctx.globalAlpha = 1;
      }
    }
  }
}

function colorFor(speed) {
  var s = isFinite(speed) ? Math.max(0, speed) : 0;
  for (var i = 0; i < BANDS.length; i++) {
    if (s < BANDS[i][1]) return BANDS[i][2];
  }
  return BANDS[BANDS.length - 1][2];
}

function strokePath(width, color) {
  ctx.lineWidth = width;
  ctx.strokeStyle = color;
  ctx.beginPath();
  for (var i = 1; i < PATH.length; i++) {
    var a = screen(PATH[i - 1][0], PATH[i - 1][1]);
    var b = screen(PATH[i][0], PATH[i][1]);
    ctx.moveTo(a.x, a.y);
    ctx.lineTo(b.x, b.y);
  }
  ctx.stroke();
}

function drawPath() {
  if (PATH.length < 2) return;
  ctx.lineCap = 'round';
  ctx.lineJoin = 'round';
  // 배경 위에서도 선이 또렷하게: 아래에 어두운(라이트 테마는 밝은) 밑선을 먼저 깐다.
  strokePath(10, DARK ? 'rgba(0,0,0,0.55)' : 'rgba(255,255,255,0.95)');
  for (var i = 1; i < PATH.length; i++) {
    var speed = (Math.max(0, PATH[i - 1][2] || 0) + Math.max(0, PATH[i][2] || 0)) / 2;
    var a = screen(PATH[i - 1][0], PATH[i - 1][1]);
    var b = screen(PATH[i][0], PATH[i][1]);
    ctx.strokeStyle = colorFor(speed);
    ctx.lineWidth = 6;
    ctx.beginPath();
    ctx.moveTo(a.x, a.y);
    ctx.lineTo(b.x, b.y);
    ctx.stroke();
  }
}

function pin(position, color, label, alignLeft) {
  var p = screen(position[0], position[1]);
  ctx.beginPath();
  ctx.arc(p.x, p.y, 13, 0, Math.PI * 2);
  ctx.fillStyle = 'rgba(0,0,0,0.35)';
  ctx.fill();
  ctx.beginPath();
  ctx.arc(p.x, p.y, 9, 0, Math.PI * 2);
  ctx.fillStyle = color;
  ctx.fill();
  ctx.lineWidth = 3;
  ctx.strokeStyle = DARK ? '#0A0C10' : '#FFFFFF';
  ctx.stroke();
  ctx.font = '600 11px sans-serif';
  ctx.fillStyle = COLORS.text;
  var x = alignLeft ? p.x + 15 : p.x - 15 - ctx.measureText(label).width;
  ctx.fillText(label, x, p.y + 4);
}

function drawPins() {
  if (PATH.length) {
    pin(PATH[0], COLORS.start, START_LABEL, true);
    pin(PATH[PATH.length - 1], COLORS.end, END_LABEL, false);
  } else if (START[0] || START[1]) {
    pin(START, COLORS.start, START_LABEL, true);
  }
}

function drawFooter() {
  ctx.font = '10px sans-serif';
  ctx.fillStyle = COLORS.dim;
  ctx.textAlign = 'left';
  ctx.fillText('© OpenStreetMap · © CARTO', 12, H - 10);
  if (offline) {
    ctx.textAlign = 'right';
    ctx.fillText('오프라인 · 격자 지도', W - 12, H - 10);
  }
  ctx.textAlign = 'left';
}

function draw() {
  ctx.clearRect(0, 0, W, H);
  drawGrid();
  drawTiles();
  drawPath();
  drawPins();
  drawFooter();
}

window.addEventListener('resize', resize);
setTimeout(function () {
  if (loaded === 0) { offline = true; schedule(); }
}, 4000);
resize();
</script>
</body></html>
"""
    }
}
