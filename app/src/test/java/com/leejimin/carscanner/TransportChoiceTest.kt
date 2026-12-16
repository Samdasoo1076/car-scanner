package com.leejimin.carscanner

import com.leejimin.carscanner.core.TransportChoice
import com.leejimin.carscanner.core.TransportKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 연결 방식 선택 규칙 (1.2.2):
 * - 데모는 상단 헤더 [데모] 필과 같은 세션 한정 모드라 prefs.transport에 저장하지 않는다.
 * - 상단 [연결]은 prefs.transport에 DEMO가 남아 있어도 CLASSIC으로 복구해 실제 어댑터에 붙는다.
 */
class TransportChoiceTest {

    // ---------------------------------------------------------------- 데모는 저장하지 않는다

    @Test
    fun `실제 통신 방식만 prefs에 저장한다`() {
        assertEquals("CLASSIC", TransportChoice.persisted(TransportKind.CLASSIC))
        assertEquals("BLE", TransportChoice.persisted(TransportKind.BLE))
        assertEquals("WIFI", TransportChoice.persisted(TransportKind.WIFI))
    }

    @Test
    fun `데모를 골라도 prefs_transport를 덮어쓰지 않는다`() {
        assertNull(TransportChoice.persisted(TransportKind.DEMO))
    }

    @Test
    fun `BLE를 쓰다가 데모를 눌러도 저장 방식은 BLE 그대로다`() {
        // 진단·설정에서 BLE를 고른 뒤 데모 칩을 누르는 흐름.
        var stored = TransportChoice.persisted(TransportKind.BLE)!!
        TransportChoice.persisted(TransportKind.DEMO)?.let { stored = it }
        assertEquals("BLE", stored)

        // 데모를 끝내고 상단 [연결]을 누르면 저장된 BLE로 실제 연결을 시도한다.
        val plan = TransportChoice.headerConnect(stored, "AA:BB:CC:DD:EE:FF")
        assertEquals(TransportKind.BLE, plan.kind)
        assertFalse(plan.recoveredFromDemo)
        assertFalse(plan.needsDevice)
    }

    // ---------------------------------------------------------------- 저장 값 읽기

    @Test
    fun `저장된 실제 방식은 그대로 읽는다`() {
        assertEquals(TransportKind.CLASSIC, TransportChoice.stored("CLASSIC"))
        assertEquals(TransportKind.BLE, TransportChoice.stored("BLE"))
        assertEquals(TransportKind.WIFI, TransportChoice.stored("WIFI"))
    }

    @Test
    fun `예전 버그로 남은 DEMO와 알 수 없는 값은 CLASSIC으로 읽는다`() {
        assertEquals(TransportKind.CLASSIC, TransportChoice.stored("DEMO"))
        assertEquals(TransportKind.CLASSIC, TransportChoice.stored(""))
        assertEquals(TransportKind.CLASSIC, TransportChoice.stored(null))
        assertEquals(TransportKind.CLASSIC, TransportChoice.stored("UNKNOWN"))
    }

    // ---------------------------------------------------------------- 상단 [연결] 버튼

    @Test
    fun `상단 연결 - DEMO가 남아 있으면 CLASSIC으로 복구해 실제 기기에 붙는다`() {
        val plan = TransportChoice.headerConnect("DEMO", "AA:BB:CC:DD:EE:FF")
        assertEquals(TransportKind.CLASSIC, plan.kind)
        assertTrue(plan.recoveredFromDemo)
        assertFalse(plan.needsDevice)
    }

    @Test
    fun `상단 연결 - DEMO에서 복구했는데 기기가 없으면 설정으로 안내한다`() {
        val plan = TransportChoice.headerConnect("DEMO", "")
        assertEquals(TransportKind.CLASSIC, plan.kind)
        assertTrue(plan.recoveredFromDemo)
        assertTrue(plan.needsDevice)
    }

    @Test
    fun `상단 연결 - 실제 방식이면 복구 없이 그대로 시도한다`() {
        val classic = TransportChoice.headerConnect("CLASSIC", "AA:BB")
        assertEquals(TransportKind.CLASSIC, classic.kind)
        assertFalse(classic.recoveredFromDemo)
        assertFalse(classic.needsDevice)

        val ble = TransportChoice.headerConnect("BLE", "AA:BB")
        assertEquals(TransportKind.BLE, ble.kind)
        assertFalse(ble.recoveredFromDemo)
        assertFalse(ble.needsDevice)

        val wifi = TransportChoice.headerConnect("WIFI", "")
        assertEquals(TransportKind.WIFI, wifi.kind)
        assertFalse(wifi.recoveredFromDemo)
        assertFalse(wifi.needsDevice)
    }

    @Test
    fun `상단 연결 - 블루투스 기기를 안 골랐으면 설정으로 안내한다`() {
        assertTrue(TransportChoice.headerConnect("CLASSIC", "").needsDevice)
        assertTrue(TransportChoice.headerConnect("BLE", "").needsDevice)
        assertFalse(TransportChoice.headerConnect("WIFI", "").needsDevice)
    }

    @Test
    fun `상단 연결 - 저장 값이 없거나 깨졌으면 CLASSIC으로 시도한다`() {
        val missing = TransportChoice.headerConnect(null, "AA:BB")
        assertEquals(TransportKind.CLASSIC, missing.kind)
        assertFalse(missing.recoveredFromDemo)
        assertFalse(missing.needsDevice)

        val broken = TransportChoice.headerConnect("???", "")
        assertEquals(TransportKind.CLASSIC, broken.kind)
        assertFalse(broken.recoveredFromDemo)
        assertTrue(broken.needsDevice)
    }
}
