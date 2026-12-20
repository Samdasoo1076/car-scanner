package com.leejimin.carscanner.ui

import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.leejimin.carscanner.core.CarSync
import com.leejimin.carscanner.core.HeaderTitle
import com.leejimin.carscanner.core.OdometerGuard
import com.leejimin.carscanner.core.Prefs
import com.leejimin.carscanner.core.TransportChoice
import com.leejimin.carscanner.core.TransportKind
import com.leejimin.carscanner.core.TransportSpec
import com.leejimin.carscanner.core.Vehicle

/**
 * 앱의 유일한 화면(셸).
 *
 * 위에는 고정 헤더(상태 점 · 차량명 · 상태/전압/프로토콜 · 테마 · 연결 필), 아래에는 4탭 내비게이션.
 * 탭은 액티비티를 새로 띄우지 않고 뷰만 바꾸므로 화면이 깜빡이지 않는다.
 */
class MainActivity : android.app.Activity(), Vehicle.Listener {

    lateinit var prefs: Prefs
        private set

    private lateinit var root: LinearLayout
    private lateinit var content: FrameLayout
    private lateinit var navRow: LinearLayout
    private lateinit var dot: View
    private lateinit var titleView: TextView
    private lateinit var subView: TextView
    private lateinit var connectPill: TextView
    private lateinit var demoChip: TextView
    private var navItems: List<LinearLayout> = emptyList()
    private var navIcons: List<IconView> = emptyList()
    private var navLabels: List<TextView> = emptyList()

    private var pages: List<TabPage> = emptyList()
    private var tab = TAB_CLUSTER
    private var awaitingConnect = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        // 과거 버전(1.2.4 이하)이 데모 고정값(92,810km)을 총 주행거리로 저장한 기기라면 앱을 열 때 비운다.
        // 사용자가 직접 저장했거나 실차 OBD에서 실제로 읽은 적이 있으면 OdometerGuard가 건드리지 않는다.
        val odometerState = prefs.odometerState()
        val cleanedOdometer = OdometerGuard.cleanPollutedOnStartup(odometerState, demo = Vehicle.status.demo)
        if (cleanedOdometer != odometerState) prefs.applyOdometerState(cleanedOdometer)
        Themes.apply(prefs.theme)
        tab = savedInstanceState?.getInt(KEY_TAB) ?: TAB_CLUSTER
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        buildUi()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(KEY_TAB, tab)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        Vehicle.addListener(this)
        applyStatus(Vehicle.status)
        pages.getOrNull(tab)?.onShown()
        flushPendingUploads()
    }

    /** 어댑터를 뽑을 때 못 올린 주행·총 주행거리가 남아 있으면 앱을 열 때 자동으로 다시 올린다. */
    private fun flushPendingUploads() {
        if (!CarSync.isLinked(this)) return
        val hasPending = runCatching {
            CarSync.queue(this).size() > 0 || OdometerGuard.needsSync(prefs.odometerState())
        }.getOrDefault(false)
        if (!hasPending) return
        Thread {
            runCatching {
                if (CarSync.queue(this).size() > 0) CarSync.uploadPending(this)
                CarSync.syncOdometerIfBehind(this)
            }
        }.apply { isDaemon = true }.start()
    }

    override fun onPause() {
        super.onPause()
        pages.getOrNull(tab)?.onHidden()
        Vehicle.removeListener(this)
    }

    // ------------------------------------------------------------------ 화면 구성

    private fun buildUi() {
        window.statusBarColor = Palette.BG
        window.navigationBarColor = Palette.BG
        applyStatusBarIcons()
        root = VStack(this).apply {
            setBackgroundColor(Palette.BG)
            fitsSystemWindows = true
        }
        root.addView(buildHeader())
        content = FrameLayout(this)
        root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(buildNav())
        setContentView(root)
        pages = listOf(ClusterPage(this), LivePage(this), CarBookPage(this), DiagPage(this))
        tab = if (tab in pages.indices) tab else TAB_CLUSTER
        showTab(tab, rebuild = true)
    }

    private fun buildHeader(): View {
        val wrapper = VStack(this)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16f), dp(10f), dp(16f), dp(10f))
        }
        dot = View(this).apply {
            background = dotDrawable(Palette.MUTED)
        }
        row.addView(dot, LinearLayout.LayoutParams(dp(8f), dp(8f)).apply { marginEnd = dp(10f) })
        val texts = VStack(this)
        titleView = label(prefs.vehicleName, 15f, Palette.TEXT, bold = true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        subView = label("연결되지 않음", 12f, Palette.DIM).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        texts.addView(titleView)
        texts.addView(subView)
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8f) })
        // 연결 전에는 데모로 바로 들어갈 수 있게 작은 필을 둔다(연결 중에는 숨긴다).
        demoChip = label("데모", 12f, Palette.AMBER, bold = true).apply {
            setPadding(dp(10f), dp(6f), dp(10f), dp(6f))
            background = GradientDrawable().apply {
                cornerRadius = dp(999f).toFloat()
                setColor(Palette.AMBER_DIM)
                setStroke(dp(1f), (Palette.AMBER and 0x00FFFFFF) or 0x55000000)
            }
            isClickable = true
            setOnClickListener { toggleDemo() }
        }
        row.addView(demoChip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = dp(6f)
        })
        row.addView(iconButton(if (Palette.dark) Icon.SUN else Icon.MOON) { toggleTheme() },
            LinearLayout.LayoutParams(dp(34f), dp(34f)).apply { marginEnd = dp(6f) })
        connectPill = pillButton("연결", PillKind.FILLED) { onConnectPill() }
        row.addView(connectPill)
        wrapper.addView(row)
        wrapper.addView(hairline())
        return wrapper
    }

    private fun buildNav(): View {
        val wrapper = VStack(this)
        wrapper.addView(hairline())
        navRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6f), 0, dp(6f))
        }
        val entries = listOf(
            Icon.GAUGE to "계기판",
            Icon.PULSE to "주행·센서",
            Icon.CAR to "차계부",
            Icon.SLIDERS to "진단·설정"
        )
        val icons = ArrayList<IconView>()
        val labels = ArrayList<TextView>()
        val items = ArrayList<LinearLayout>()
        entries.forEachIndexed { index, entry ->
            val item = VStack(this).apply {
                gravity = Gravity.CENTER
                isClickable = true
                setOnClickListener { selectTab(index) }
            }
            val icon = IconView(this, entry.first).apply { tint = Palette.MUTED }
            val text = label(entry.second, 11f, Palette.MUTED)
            item.addView(icon, LinearLayout.LayoutParams(dp(20f), dp(20f)))
            item.addView(text, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(4f)
            })
            icons.add(icon)
            labels.add(text)
            items.add(item)
            navRow.addView(item, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        navIcons = icons
        navLabels = labels
        navItems = items
        wrapper.addView(navRow)
        return wrapper
    }

    fun selectTab(index: Int) {
        if (index == tab) return
        showTab(index)
    }

    /** 다른 페이지에서 특정 탭(및 세그먼트)으로 보낼 때. */
    fun openTab(index: Int, sub: Int = 0) {
        if (index != tab) showTab(index)
        val page = pages.getOrNull(index) ?: return
        page.attach(content)
        when (page) {
            is LivePage -> page.select(sub)
            is DiagPage -> page.select(sub)
        }
    }

    private fun showTab(index: Int, rebuild: Boolean = false) {
        if (index !in pages.indices) return
        if (!rebuild) pages.getOrNull(tab)?.onHidden()
        tab = index
        val page = pages[index]
        page.attach(content)
        for (item in pages) {
            val view = item.root
            if (view != null) view.visibility = if (item === page) View.VISIBLE else View.GONE
        }
        page.onShown()
        styleNav()
    }

    private fun styleNav() {
        navIcons.forEachIndexed { index, icon ->
            val active = index == tab
            icon.tint = if (active) Palette.TEXT else Palette.MUTED
            navLabels[index].setTextColor(if (active) Palette.TEXT else Palette.MUTED)
            navLabels[index].typeface = android.graphics.Typeface.create(
                "sans-serif-medium", android.graphics.Typeface.NORMAL
            )
        }
    }

    // ------------------------------------------------------------------ 테마

    private fun toggleTheme() {
        pages.getOrNull(tab)?.onHidden()
        val next = Themes.next(prefs.theme)
        prefs.theme = next
        Themes.apply(next)
        // 화면을 같은 자리에서 다시 만든다(탭 위치 유지, 카드가 아니라 새 색으로 다시 그린다).
        buildUi()
        applyStatus(Vehicle.status)
    }

    private fun applyStatusBarIcons() {
        @Suppress("DEPRECATION")
        val flags = window.decorView.systemUiVisibility
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (Palette.dark) {
            flags and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
        } else {
            flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        }
    }

    // ------------------------------------------------------------------ 헤더 갱신

    fun refreshHeader() {
        applyStatus(Vehicle.status)
    }

    private fun applyStatus(status: Vehicle.Status) {
        if (!::titleView.isInitialized) return
        // 연결 중 VIN으로 판별된 차종이 있으면 그 이름을, 없으면 설정의 차량 이름을 보여 준다.
        titleView.text = HeaderTitle.forStatus(status.detectedVehicle, prefs.vehicleName)
        val color = when {
            status.phase == Vehicle.Phase.READY && status.demo -> Palette.AMBER
            status.phase == Vehicle.Phase.READY -> Palette.GREEN
            status.phase == Vehicle.Phase.CONNECTING -> Palette.AMBER
            status.phase == Vehicle.Phase.ERROR -> Palette.RED
            else -> Palette.MUTED
        }
        dot.background = dotDrawable(color)

        val head = when (status.phase) {
            Vehicle.Phase.READY -> if (status.demo) "데모 주행 중" else "연결됨"
            Vehicle.Phase.CONNECTING -> "연결 중…"
            Vehicle.Phase.ERROR -> "연결 오류"
            Vehicle.Phase.IDLE -> "연결되지 않음"
        }
        val parts = ArrayList<String>()
        parts.add(head)
        status.voltage?.let { parts.add("%.1fV".format(it)) }
        if (status.protocol.isNotBlank()) parts.add(status.protocol)
        if (status.phase == Vehicle.Phase.READY && status.supportedCount > 0) parts.add("PID ${status.supportedCount}")
        subView.text = parts.joinToString(" · ")
        subView.setTextColor(if (status.phase == Vehicle.Phase.ERROR) Palette.RED else Palette.DIM)

        val ready = status.phase == Vehicle.Phase.READY
        val connecting = status.phase == Vehicle.Phase.CONNECTING
        when {
            ready && status.demo -> stylePill("데모 끄기", Palette.AMBER_DIM, Palette.AMBER)
            ready -> stylePill("연결됨 · 해제", Palette.GREEN_DIM, Palette.GREEN)
            connecting -> stylePill("연결 중…", Palette.SUBTLE, Palette.DIM)
            else -> stylePill("연결", 0, Palette.BG, filled = true)
        }
        demoChip.visibility = if (ready || connecting) View.GONE else View.VISIBLE
    }

    /** 헤더의 데모 필. 이미 데모면 끈다. */
    private fun toggleDemo() {
        if (Vehicle.status.phase == Vehicle.Phase.READY && Vehicle.status.demo) {
            Vehicle.disconnect()
            return
        }
        ensureNotifications {
            Vehicle.config(prefs.displacementCc)
            Vehicle.connect(this, TransportSpec(TransportKind.DEMO))
        }
    }

    private fun stylePill(text: String, background: Int, textColor: Int, filled: Boolean = false) {
        connectPill.text = text
        connectPill.setTextColor(textColor)
        connectPill.background = GradientDrawable().apply {
            cornerRadius = dp(999f).toFloat()
            if (filled) {
                setColor(Palette.TEXT)
            } else {
                setColor(background)
            }
            if (!filled) setStroke(dp(1f), (textColor and 0x00FFFFFF) or 0x40000000)
        }
        if (filled) connectPill.setTextColor(Palette.BG)
    }

    private fun dotDrawable(color: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
    }

    // ------------------------------------------------------------------ 연결

    private fun onConnectPill() {
        when {
            Vehicle.status.phase == Vehicle.Phase.READY -> Vehicle.disconnect()
            Vehicle.status.phase == Vehicle.Phase.CONNECTING -> toast("연결 중입니다")
            else -> startConnection()
        }
    }

    private fun startConnection() {
        val bluetooth = Permissions.missing(this)
        val location = Permissions.missingLocation(this)
        val request = (bluetooth + location).distinct()
        if (request.isNotEmpty()) {
            awaitingConnect = true
            requestPermissions(request.toTypedArray(), REQUEST_CONNECT)
            return
        }
        ensureNotifications { connectNow() }
    }

    /** 진단·설정에서 연결 방식을 골라 바로 연결할 때. */
    fun connectCurrent(kind: TransportKind) {
        // 데모는 저장하지 않는다 — 헤더 [데모] 필과 같은 세션 한정 모드. 실제 통신 방식만 prefs에 남긴다.
        TransportChoice.persisted(kind)?.let { prefs.transport = it }
        if (kind == TransportKind.DEMO) {
            ensureNotifications {
                Vehicle.config(prefs.displacementCc)
                Vehicle.connect(this, TransportSpec(TransportKind.DEMO))
            }
            return
        }
        if ((kind == TransportKind.CLASSIC || kind == TransportKind.BLE) && prefs.deviceAddress.isBlank()) {
            toast("페어링된 ELM327 기기를 먼저 선택해 주세요")
            openTab(TAB_DIAG, 1)
            return
        }
        startConnection()
    }

    /**
     * 연결 유지 알림 권한(Android 13+)을 연결하는 김에 한 번 묻는다.
     * 거부해도 연결과 백그라운드 유지는 그대로 진행되고, 알림만 보이지 않는다.
     */
    private fun ensureNotifications(action: () -> Unit) {
        val missing = Permissions.missingNotifications(this)
        if (missing.isEmpty()) {
            action()
            return
        }
        pendingAction = action
        requestPermissions(missing.toTypedArray(), REQUEST_NOTIFICATIONS)
    }

    private fun connectNow() {
        // 예전에는 진단·설정에서 데모를 고르면 prefs.transport에 DEMO가 저장돼, 상단 [연결]이
        // 데모로 붙어 버렸다. 데모가 남아 있으면 CLASSIC으로 복구한 뒤 실제 어댑터 연결을 시도한다.
        val plan = TransportChoice.headerConnect(prefs.transport, prefs.deviceAddress)
        if (plan.recoveredFromDemo) prefs.transport = plan.kind.name
        val spec = prefs.spec()
        if (plan.needsDevice) {
            toast("연결 설정에서 ELM327 기기를 먼저 선택해 주세요")
            openTab(TAB_DIAG, 1)
            return
        }
        Vehicle.config(prefs.displacementCc)
        Vehicle.connect(this, spec)
    }

    private var pendingAction: (() -> Unit)? = null

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        when (requestCode) {
            REQUEST_CONNECT -> {
                val bluetoothMissing = Permissions.missing(this)
                val locationMissing = Permissions.missingLocation(this)
                if (locationMissing.isNotEmpty() && bluetoothMissing.isEmpty()) {
                    toast("위치 권한을 허용하지 않아 출발·도착 지명은 기록되지 않습니다")
                }
                if (bluetoothMissing.isNotEmpty()) {
                    toast("블루투스 권한을 허용해야 어댑터에 연결할 수 있습니다")
                    awaitingConnect = false
                    return
                }
                if (awaitingConnect) {
                    awaitingConnect = false
                    ensureNotifications { connectNow() }
                }
            }
            REQUEST_NOTIFICATIONS -> {
                if (grantResults.isEmpty() || grantResults.any { it != PackageManager.PERMISSION_GRANTED }) {
                    toast("알림을 허용하지 않아 상단 표시는 나오지 않습니다. 연결 유지는 계속 동작합니다")
                }
                val action = pendingAction
                pendingAction = null
                action?.invoke()
            }
        }
    }

    // ------------------------------------------------------------------ 차량 이벤트

    override fun onStatus(status: Vehicle.Status) {
        applyStatus(status)
    }

    override fun onSample(sample: Vehicle.Sample) {
        pages.getOrNull(tab)?.onSample(sample)
    }

    private fun dp(value: Float): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val TAB_CLUSTER = 0
        const val TAB_LIVE = 1
        const val TAB_CARBOOK = 2
        const val TAB_DIAG = 3

        const val REQUEST_CONNECT = 1001
        const val REQUEST_NOTIFICATIONS = 1002

        private const val KEY_TAB = "tab"
    }
}
