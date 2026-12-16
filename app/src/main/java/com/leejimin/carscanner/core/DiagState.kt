package com.leejimin.carscanner.core

/** 진단 화면이 마지막으로 읽은 결과. 계기판의 자가진단 줄이 같은 값을 보여 준다. */
object DiagState {

    @Volatile var codes: List<String>? = null
        private set

    @Volatile var monitor: MonitorStatus.Report? = null
        private set

    @Volatile var readAtMs: Long = 0L
        private set

    fun recordCodes(list: List<String>) {
        codes = list
        readAtMs = System.currentTimeMillis()
    }

    fun recordMonitor(report: MonitorStatus.Report?) {
        monitor = report
        readAtMs = System.currentTimeMillis()
    }

    fun reset() {
        codes = null
        monitor = null
        readAtMs = 0L
    }
}
