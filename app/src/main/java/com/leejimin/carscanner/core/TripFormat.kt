package com.leejimin.carscanner.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 차계부 주행 기록 줄에 쓰는 시각 문구. Android 없이 시험할 수 있게 따로 둔다.
 *
 * 예: `오늘 08:42 ~ 09:06 (24분)` · 자정을 넘긴 주행은 `어제 23:50 ~ 오늘 00:12 (22분)`.
 */
object TripFormat {

    val ZONE: ZoneId = ZoneId.of("Asia/Seoul")

    private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.KOREA)

    fun clock(epochMs: Long): String = CLOCK.format(Instant.ofEpochMilli(epochMs).atZone(ZONE))

    /** 오늘 · 어제 · 12.15 */
    fun dayLabel(epochMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val date = dateOf(epochMs)
        val today = dateOf(nowMs)
        return when {
            date == today -> "오늘"
            date == today.minusDays(1) -> "어제"
            else -> "%d.%02d".format(date.monthValue, date.dayOfMonth)
        }
    }

    /** 48초 · 24분 · 1시간 5분 */
    fun duration(seconds: Long): String {
        val total = seconds.coerceAtLeast(0L)
        if (total < 60) return "${total}초"
        val minutes = total / 60
        if (minutes < 60) return "${minutes}분"
        val hours = minutes / 60
        val rest = minutes % 60
        return if (rest == 0L) "${hours}시간" else "${hours}시간 ${rest}분"
    }

    /** 출발 ~ 도착 시각과 걸린 시간. 같은 날이면 날짜는 한 번만 쓴다. */
    fun range(startMs: Long, endMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val startDay = dayLabel(startMs, nowMs)
        val endDay = dayLabel(endMs, nowMs)
        val span = duration((endMs - startMs) / 1000L)
        return if (startDay == endDay) {
            "$startDay ${clock(startMs)} ~ ${clock(endMs)} ($span)"
        } else {
            "$startDay ${clock(startMs)} ~ $endDay ${clock(endMs)} ($span)"
        }
    }

    private fun dateOf(epochMs: Long): LocalDate = Instant.ofEpochMilli(epochMs).atZone(ZONE).toLocalDate()
}
