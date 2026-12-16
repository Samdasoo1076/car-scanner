package com.leejimin.carscanner.ui

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 목업의 UI 부품: 카드 박스 없이 1px 구분선으로만 나누는 리스트, 알약 버튼, 세그먼트 바.
 *
 * 모든 조각이 테마 색(Palette)을 그때그때 읽으므로 테마를 바꾸면 화면을 다시 만들어 그린다.
 */

fun Context.space(heightDp: Float): View = View(this).apply {
    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp))
}

fun Context.widthSpace(widthDp: Float): View = View(this).apply {
    layoutParams = LinearLayout.LayoutParams(dp(widthDp), 1)
}

/** 가로 1px 구분선. */
fun Context.hairline(color: Int = Palette.BORDER, height: Float = 1f): View = View(this).apply {
    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(height))
    setBackgroundColor(color)
}

/** 세로 1px 구분선. */
fun Context.vHairline(heightDp: Float, color: Int = Palette.BORDER): View = View(this).apply {
    layoutParams = LinearLayout.LayoutParams(dp(1f), dp(heightDp))
    setBackgroundColor(color)
}

/**
 * 세로 스택. 자식을 넣을 때 기본으로 가로를 꽉 채운다(목업의 풀블리드 구조).
 * LinearLayout은 기본이 WRAP_CONTENT라, 폭을 지정하지 않고 addView하면 가중치(weight) 자식이 0폭이 된다.
 */
open class VStack(context: Context) : LinearLayout(context) {

    init {
        orientation = LinearLayout.VERTICAL
    }

    override fun addView(child: View?) {
        if (child == null) return
        val existing = child.layoutParams
        if (existing is LayoutParams) super.addView(child, existing)
        else super.addView(child, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }
}

/** 위쪽에 1px 선을 두고 행을 차례로 붙이는 리스트 묶음. */
class ListGroup(context: Context) : LinearLayout(context) {

    private val ctx: Context = context

    init {
        orientation = LinearLayout.VERTICAL
    }

    fun row(view: View): ListGroup {
        addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(View(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dp(1f))
            setBackgroundColor(Palette.BORDER)
        })
        return this
    }
}

fun Context.listGroup(): ListGroup = ListGroup(this)

/** 값 오른쪽에 붙는 작은 알약 배지. */
fun Context.badge(text: String, color: Int): TextView = TextView(this).apply {
    this.text = text
    textSize = 11f
    setTextColor(color)
    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    includeFontPadding = false
    setPadding(dp(9f), dp(3f), dp(9f), dp(3f))
    background = GradientDrawable().apply {
        cornerRadius = dp(999f).toFloat()
        setColor((color and 0x00FFFFFF) or 0x24000000)
    }
}

/** 값·배지를 나중에 바꿀 수 있게 뷰를 함께 돌려주는 리스트 행. */
class RowHandle(val view: LinearLayout, val value: TextView?, val badge: TextView?)

/**
 * 목업의 리스트 한 줄. 왼쪽 아이콘 + 제목/부제, 오른쪽 값·배지·스위치.
 * onClick이 있으면 누를 수 있다.
 */
fun Context.listRow(
    title: String,
    sub: String? = null,
    icon: Icon? = null,
    value: String? = null,
    unit: String? = null,
    valueColor: Int = Palette.TEXT,
    badgeText: String? = null,
    badgeColor: Int = Palette.DIM,
    trailing: View? = null,
    chevron: Boolean = false,
    subMaxLines: Int = 1,
    onClick: (() -> Unit)? = null
): LinearLayout = stateRow(
    title, sub, icon, value, unit, valueColor, badgeText, badgeColor, trailing, chevron, subMaxLines, onClick
).view

fun Context.stateRow(
    title: String,
    sub: String? = null,
    icon: Icon? = null,
    value: String? = null,
    unit: String? = null,
    valueColor: Int = Palette.TEXT,
    badgeText: String? = null,
    badgeColor: Int = Palette.DIM,
    trailing: View? = null,
    chevron: Boolean = false,
    subMaxLines: Int = 1,
    onClick: (() -> Unit)? = null
): RowHandle {
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16f), dp(13f), dp(16f), dp(13f))
        if (onClick != null) {
            isClickable = true
            setOnClickListener { onClick() }
        }
    }
    if (icon != null) {
        row.addView(IconView(this, icon).apply {
            tint = Palette.DIM
        }, LinearLayout.LayoutParams(dp(20f), dp(20f)).apply { marginEnd = dp(12f) })
    }
    val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val titleView = label(title, 14f, Palette.TEXT)
    titleView.maxLines = 1
    titleView.ellipsize = TextUtils.TruncateAt.END
    texts.addView(titleView)
    if (!sub.isNullOrBlank()) {
        val subView = label(sub, 12f, Palette.DIM)
        subView.maxLines = subMaxLines.coerceAtLeast(1)
        subView.ellipsize = TextUtils.TruncateAt.END
        texts.addView(subView)
    }
    row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

    val right = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    var valueView: TextView? = null
    if (value != null) {
        valueView = label(value, 15f, valueColor, bold = true)
        right.addView(valueView)
    }
    if (unit != null) {
        right.addView(label(unit, 12f, Palette.MUTED).apply { setPadding(dp(2f), 0, 0, 0) })
    }
    var badgeView: TextView? = null
    if (badgeText != null) {
        if (value != null) right.addView(widthSpace(8f))
        badgeView = badge(badgeText, badgeColor)
        right.addView(badgeView)
    }
    if (trailing != null) {
        if (right.childCount > 0) right.addView(widthSpace(8f))
        right.addView(trailing)
    }
    if (chevron) {
        right.addView(
            IconView(this, Icon.CHEVRON).apply { tint = Palette.MUTED },
            LinearLayout.LayoutParams(dp(14f), dp(14f)).apply { marginStart = dp(4f) }
        )
    }
    row.addView(right)
    return RowHandle(row, valueView, badgeView)
}

/** 구역 제목 + 오른쪽 동작 문구. */
fun Context.sectionHeader(title: String, action: String? = null, onAction: (() -> Unit)? = null): LinearLayout {
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16f), dp(18f), dp(16f), dp(8f))
    }
    row.addView(label(title.uppercase(), 11f, Palette.MUTED, bold = true).apply {
        letterSpacing = 0.06f
    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    if (action != null) {
        val actionView = label(action, 12f, Palette.ACCENT, bold = true).apply {
            isClickable = onAction != null
            setPadding(dp(4f), dp(4f), 0, dp(4f))
            if (onAction != null) setOnClickListener { onAction() }
        }
        row.addView(actionView)
    }
    return row
}

enum class PillKind { FILLED, ACCENT, OUTLINE }

fun Context.pillButton(text: String, kind: PillKind = PillKind.OUTLINE, onClick: (() -> Unit)? = null): TextView =
    TextView(this).apply {
        this.text = text
        textSize = 13f
        gravity = Gravity.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        includeFontPadding = false
        setPadding(dp(16f), dp(9f), dp(16f), dp(9f))
        when (kind) {
            PillKind.FILLED -> {
                setTextColor(Palette.BG)
                background = GradientDrawable().apply {
                    cornerRadius = dp(999f).toFloat()
                    setColor(Palette.TEXT)
                }
            }
            PillKind.ACCENT -> {
                setTextColor(0xFF061018.toInt())
                background = GradientDrawable().apply {
                    cornerRadius = dp(999f).toFloat()
                    setColor(Palette.ACCENT)
                }
            }
            PillKind.OUTLINE -> {
                setTextColor(Palette.TEXT)
                background = GradientDrawable().apply {
                    cornerRadius = dp(999f).toFloat()
                    setColor(Color.TRANSPARENT)
                    setStroke(dp(1f), Palette.BORDER_STRONG)
                }
            }
        }
        if (onClick != null) {
            isClickable = true
            setOnClickListener { onClick() }
        }
    }

/** 동그란 아이콘 버튼(테마 전환 등). */
fun Context.iconButton(icon: Icon, onClick: () -> Unit): View {
    val box = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        isClickable = true
        setOnClickListener { onClick() }
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.TRANSPARENT)
            setStroke(dp(1f), Palette.BORDER)
        }
    }
    box.addView(IconView(this, icon).apply { tint = Palette.DIM }, LinearLayout.LayoutParams(dp(16f), dp(16f)))
    return box.apply { layoutParams = LinearLayout.LayoutParams(dp(34f), dp(34f)) }
}

/** 상단 세그먼트 바. 목업처럼 얇은 1px 선 위에 알약 버튼을 나란히 둔다. */
class SegBar(context: Context) : LinearLayout(context) {

    private val ctx: Context = context
    private val row = LinearLayout(context)
    private var chips: List<TextView> = emptyList()

    var onSelect: ((Int) -> Unit)? = null
    var selected: Int = 0
        private set

    init {
        orientation = LinearLayout.VERTICAL
        val scroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            setPadding(ctx.dp(16f), ctx.dp(10f), ctx.dp(16f), ctx.dp(10f))
        }
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        scroll.addView(row)
        addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(View(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dp(1f))
            setBackgroundColor(Palette.BORDER)
        })
    }

    fun setItems(items: List<String>, selectedIndex: Int = 0) {
        selected = selectedIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
        row.removeAllViews()
        chips = items.mapIndexed { index, item ->
            val chip = TextView(ctx).apply {
                text = item
                textSize = 13f
                includeFontPadding = false
                setPadding(ctx.dp(12f), ctx.dp(6f), ctx.dp(12f), ctx.dp(6f))
                isClickable = true
                setOnClickListener { select(index) }
            }
            row.addView(
                chip,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = ctx.dp(4f)
                }
            )
            chip
        }
        style()
    }

    fun select(index: Int) {
        if (index !in chips.indices || index == selected) return
        selected = index
        style()
        onSelect?.invoke(index)
    }

    private fun style() {
        chips.forEachIndexed { index, chip ->
            val active = index == selected
            chip.setTextColor(if (active) Palette.TEXT else Palette.DIM)
            chip.background = GradientDrawable().apply {
                cornerRadius = ctx.dp(999f).toFloat()
                setColor(if (active) Palette.HOVER else Color.TRANSPARENT)
            }
        }
    }
}

/** 큰 숫자 히어로 블록. 제목/값/보조 문구를 화면이 계속 갱신할 수 있게 돌려준다. */
class HeroBlock(context: Context) : LinearLayout(context) {

    private val ctx: Context = context

    val kicker: TextView
    val figure: TextView
    val meta: TextView
    val body = LinearLayout(context)

    init {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.BOTTOM
        setPadding(ctx.dp(16f), ctx.dp(20f), ctx.dp(16f), ctx.dp(16f))
        body.orientation = LinearLayout.VERTICAL
        kicker = ctx.label("", 12f, Palette.DIM)
        figure = ctx.label("—", 30f, Palette.TEXT, bold = true)
        meta = ctx.label("", 12f, Palette.GREEN).apply { setPadding(0, ctx.dp(6f), 0, 0) }
        body.addView(kicker)
        body.addView(figure)
        body.addView(meta)
        addView(body, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }
}

/** 3열 수치 스트립. 열 사이는 1px 선 하나뿐이다. */
class MetricStrip(context: Context) : LinearLayout(context) {

    private val ctx: Context = context
    val values: MutableList<TextView> = ArrayList()

    init {
        orientation = LinearLayout.HORIZONTAL
    }

    fun setCells(cells: List<Pair<String, String>>) {
        removeAllViews()
        values.clear()
        for ((index, cell) in cells.withIndex()) {
            if (index > 0) {
                addView(View(ctx).apply {
                    layoutParams = LinearLayout.LayoutParams(ctx.dp(1f), ctx.dp(34f)).apply {
                        topMargin = ctx.dp(12f)
                    }
                    setBackgroundColor(Palette.BORDER)
                })
            }
            val column = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(ctx.dp(8f), ctx.dp(14f), ctx.dp(8f), ctx.dp(14f))
            }
            column.addView(ctx.label(cell.first, 11f, Palette.DIM).apply { gravity = Gravity.CENTER })
            val valueRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, ctx.dp(4f), 0, 0)
            }
            val number = ctx.label("—", 19f, Palette.TEXT, bold = true)
            values.add(number)
            valueRow.addView(number)
            if (cell.second.isNotBlank()) {
                valueRow.addView(ctx.label(cell.second, 11f, Palette.MUTED).apply { setPadding(ctx.dp(2f), 0, 0, 0) })
            }
            column.addView(valueRow)
            addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
    }
}

/** 제목/값 한 줄 + 얇은 레일. */
fun Context.railRow(label: String, value: String, fraction: Float, color: Int): LinearLayout {
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16f), dp(10f), dp(16f), dp(10f))
    }
    val head = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    head.addView(this.label(label, 12f, Palette.DIM), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    head.addView(this.label(value, 12f, Palette.TEXT, bold = true))
    column.addView(head)
    column.addView(RailView(this).apply {
        this.fraction = fraction
        this.barColor = color
    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4f)).apply { topMargin = dp(6f) })
    return column
}

/** 입력 폼 다이얼로그. 필드 (이름, 기본값, 숫자 여부). */
fun Context.formDialog(
    title: String,
    fields: List<Triple<String, String, Boolean>>,
    positive: String = "저장",
    onOk: (List<String>) -> Unit
) {
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20f), dp(8f), dp(20f), 0)
    }
    val inputs = ArrayList<EditText>()
    for ((name, value, numeric) in fields) {
        column.addView(label(name, 11f, Palette.DIM))
        val field = editText(name, value, numeric = numeric)
        column.addView(field)
        column.addView(space(6f))
        inputs.add(field)
    }
    AlertDialog.Builder(this)
        .setTitle(title)
        .setView(column)
        .setNegativeButton("취소", null)
        .setPositiveButton(positive) { _, _ -> onOk(inputs.map { it.text.toString().trim() }) }
        .show()
}

fun Context.confirmDialog(title: String, message: String, positive: String, onOk: () -> Unit) {
    AlertDialog.Builder(this)
        .setTitle(title)
        .setMessage(message)
        .setNegativeButton("취소", null)
        .setPositiveButton(positive) { _, _ -> onOk() }
        .show()
}
