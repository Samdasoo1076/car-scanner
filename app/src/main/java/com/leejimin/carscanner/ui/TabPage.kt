package com.leejimin.carscanner.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.leejimin.carscanner.core.Vehicle

/**
 * 하단 탭 하나. 화면(Activity)은 [MainActivity] 하나이고, 탭을 바꾸면 이 페이지의 뷰만
 * 보이거나 숨는다(다시 만들지 않아 깜빡임이 없다).
 */
abstract class TabPage(protected val host: MainActivity) {

    protected val context: Context get() = host

    var root: View? = null
        private set

    protected var column: LinearLayout? = null
        private set

    /** 페이지 본문을 만든다. 테마를 바꾸면 새 인스턴스로 다시 만든다. */
    protected abstract fun buildInto(column: LinearLayout)

    fun attach(container: FrameLayout): View {
        root?.let { return it }
        val scroll = ScrollView(host).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
        }
        val content = VStack(host).apply {
            setPadding(0, 0, 0, dp(28f))
        }
        scroll.addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        container.addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        column = content
        buildInto(content)
        root = scroll
        return scroll
    }

    open fun onStatus(status: Vehicle.Status) {}
    open fun onSample(sample: Vehicle.Sample) {}
    open fun onShown() {}
    open fun onHidden() {}

    // 페이지 코드가 Context 확장을 그대로 쓰도록 얇게 이어 준다.
    protected fun dp(value: Float): Int = context.dp(value)

    protected fun label(
        content: CharSequence,
        size: Float = 14f,
        color: Int = Palette.TEXT,
        bold: Boolean = false,
        mono: Boolean = false
    ): TextView = context.label(content, size, color, bold, mono)

    protected fun hairline(color: Int = Palette.BORDER): android.view.View = context.hairline(color)
    protected fun space(heightDp: Float): android.view.View = context.space(heightDp)
    protected fun widthSpace(widthDp: Float): android.view.View = context.widthSpace(widthDp)
    protected fun listGroup(): ListGroup = context.listGroup()

    protected fun sectionHeader(title: String, action: String? = null, onAction: (() -> Unit)? = null): LinearLayout =
        context.sectionHeader(title, action, onAction)

    protected fun stateRow(
        title: String,
        sub: String? = null,
        icon: Icon? = null,
        value: String? = null,
        unit: String? = null,
        valueColor: Int = Palette.TEXT,
        badgeText: String? = null,
        badgeColor: Int = Palette.DIM,
        trailing: android.view.View? = null,
        chevron: Boolean = false,
        subMaxLines: Int = 1,
        onClick: (() -> Unit)? = null
    ): RowHandle = context.stateRow(
        title, sub, icon, value, unit, valueColor, badgeText, badgeColor, trailing, chevron, subMaxLines, onClick
    )

    protected fun listRow(
        title: String,
        sub: String? = null,
        icon: Icon? = null,
        value: String? = null,
        unit: String? = null,
        valueColor: Int = Palette.TEXT,
        badgeText: String? = null,
        badgeColor: Int = Palette.DIM,
        trailing: android.view.View? = null,
        chevron: Boolean = false,
        subMaxLines: Int = 1,
        onClick: (() -> Unit)? = null
    ): LinearLayout = context.listRow(
        title, sub, icon, value, unit, valueColor, badgeText, badgeColor, trailing, chevron, subMaxLines, onClick
    )

    protected fun badge(text: String, color: Int): TextView = context.badge(text, color)

    protected fun pillButton(text: String, kind: PillKind = PillKind.OUTLINE, onClick: (() -> Unit)? = null): TextView =
        context.pillButton(text, kind, onClick)

    protected fun iconButton(icon: Icon, onClick: () -> Unit): android.view.View = context.iconButton(icon, onClick)

    protected fun railRow(label: String, value: String, fraction: Float, color: Int): LinearLayout =
        context.railRow(label, value, fraction, color)

    protected fun formDialog(
        title: String,
        fields: List<Triple<String, String, Boolean>>,
        positive: String = "저장",
        onOk: (List<String>) -> Unit
    ) = context.formDialog(title, fields, positive, onOk)

    protected fun confirmDialog(title: String, message: String, positive: String, onOk: () -> Unit) =
        context.confirmDialog(title, message, positive, onOk)

    protected fun editText(hint: String, value: String, numeric: Boolean = false) =
        context.editText(hint, value, numeric)

    protected fun toast(message: String) = context.toast(message)
}
