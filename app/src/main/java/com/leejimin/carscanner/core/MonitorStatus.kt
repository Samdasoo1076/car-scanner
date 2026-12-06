package com.leejimin.carscanner.core

/** Mode 01 PID 01 / 41 readiness (emissions self-test) decoding, SAE J1979 gasoline layout. */
object MonitorStatus {

    enum class State(val label: String) { PASS("PASS"), INCOMPLETE("INC"), NOT_SUPPORTED("N/A") }

    data class Item(val name: String, val state: State)

    data class Report(val milOn: Boolean, val dtcCount: Int, val items: List<Item>) {
        val passCount: Int get() = items.count { it.state == State.PASS }
        val incompleteCount: Int get() = items.count { it.state == State.INCOMPLETE }
        val supportedCount: Int get() = items.count { it.state != State.NOT_SUPPORTED }
    }

    private val spareNames = listOf(
        "촉매 정화", "가열 촉매", "증발가스 시스템", "2차 공기 분사",
        "A/C 냉매", "O2 센서", "O2 센서 히터", "EGR 시스템"
    )

    fun parse(bytes: IntArray): Report? {
        if (bytes.size < 4) return null
        val a = bytes[0]
        val b = bytes[1]
        val c = bytes[2]
        val d = bytes[3]
        val items = ArrayList<Item>(11)
        // Byte B: bits 0-2 supported (0 = yes), bits 3-5 incomplete (1 = yes).
        items.add(Item("실화 감지", continuous(b, 0)))
        items.add(Item("연료 시스템", continuous(b, 1)))
        items.add(Item("종합 부품 감지", continuous(b, 2)))
        // Bytes C/D: same bit position, C = supported, D = incomplete.
        for (bit in 0 until 8) items.add(Item(spareNames[bit], state(c, d, bit)))
        return Report((a and 0x80) != 0, a and 0x7F, items)
    }

    private fun continuous(b: Int, bit: Int): State {
        if (((b shr bit) and 1) != 0) return State.NOT_SUPPORTED
        return if (((b shr (bit + 3)) and 1) != 0) State.INCOMPLETE else State.PASS
    }

    private fun state(supported: Int, incomplete: Int, bit: Int): State {
        if (((supported shr bit) and 1) != 0) return State.NOT_SUPPORTED
        return if (((incomplete shr bit) and 1) != 0) State.INCOMPLETE else State.PASS
    }

    fun describe(state: State): String = state.label
}
