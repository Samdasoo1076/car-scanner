package com.leejimin.carscanner

import com.leejimin.carscanner.core.LocationPolicy
import com.leejimin.carscanner.core.PlaceName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 출발·도착 지점:
 * - 안드로이드 Geocoder가 주는 주소 조각에서 "구 + 동" 정도의 짧은 지명을 고른다.
 * - 지명을 못 받으면 좌표 요약으로 대신한다.
 * - 위치 수집은 10초·50m 저전력, 지명 재조회는 250m·45초로 제한한다.
 */
class PlaceNameTest {

    @Test
    fun `구와 동이 있으면 구 동 순서로 만든다`() {
        assertEquals("송파구 가락동", PlaceName.fromParts("송파구", "가락동"))
        // 여러 동이 섞여 오면 먼저 온(더 구체적인 필드의) 동을 쓴다.
        assertEquals("강남구 역삼동", PlaceName.fromParts("강남구", "역삼동", "가락동"))
    }

    @Test
    fun `주소 한 줄에서도 같은 지명을 뽑는다`() {
        assertEquals(
            "송파구 가락동",
            PlaceName.fromParts("대한민국 서울특별시 송파구 가락동 123-4")
        )
    }

    @Test
    fun `동만 있으면 동만 쓴다`() {
        assertEquals("역삼동", PlaceName.fromParts(null, "역삼동"))
    }

    @Test
    fun `구만 있으면 구만 쓴다`() {
        assertEquals("송파구", PlaceName.fromParts("송파구", null))
    }

    @Test
    fun `도로명만 있으면 도로명을 쓴다`() {
        assertEquals("송파대로", PlaceName.fromParts("송파대로"))
    }

    @Test
    fun `숫자와 나라 이름은 지명으로 쓰지 않는다`() {
        assertEquals("하남시", PlaceName.fromParts("대한민국", "경기도 하남시", "123"))
        assertNull(PlaceName.fromParts("123", "456"))
        assertNull(PlaceName.fromParts(null, " ", ""))
    }

    @Test
    fun `좌표 요약은 소수 세 자리`() {
        assertEquals("37.501,127.037", PlaceName.coordinate(37.5012, 127.0374))
    }

    @Test
    fun `빈 지명은 쓸 수 없다`() {
        assertFalse(PlaceName.isUsable(null))
        assertFalse(PlaceName.isUsable("  "))
        assertTrue(PlaceName.isUsable("가락동"))
    }
}

class LocationPolicyTest {

    private val lat = 37.5012
    private val lon = 127.0374

    @Test
    fun `같은 좌표의 거리는 0`() {
        assertEquals(0.0, LocationPolicy.distanceMeters(lat, lon, lat, lon), 0.001)
    }

    @Test
    fun `위도 0_01도는 약 1_1km`() {
        val distance = LocationPolicy.distanceMeters(lat, lon, lat + 0.01, lon)
        assertTrue("distance=$distance", distance in 1100.0..1120.0)
    }

    @Test
    fun `처음 좌표는 항상 지명을 조회한다`() {
        assertTrue(LocationPolicy.shouldGeocode(null, null, 0L, lat, lon, 1_000L))
    }

    @Test
    fun `제자리에 있으면 다시 조회하지 않는다`() {
        assertFalse(LocationPolicy.shouldGeocode(lat, lon, 1_000L, lat, lon, 2_000L))
    }

    @Test
    fun `250m 넘게 움직이면 다시 조회한다`() {
        assertTrue(LocationPolicy.shouldGeocode(lat, lon, 1_000L, lat + 0.003, lon, 2_000L))
        assertFalse(LocationPolicy.shouldGeocode(lat, lon, 1_000L, lat + 0.001, lon, 2_000L))
    }

    @Test
    fun `45초가 지나면 같은 자리에서도 한 번 더 조회한다`() {
        assertTrue(
            LocationPolicy.shouldGeocode(lat, lon, 1_000L, lat, lon, 1_000L + LocationPolicy.GEOCODE_MIN_INTERVAL_MS)
        )
        assertFalse(
            LocationPolicy.shouldGeocode(lat, lon, 1_000L, lat, lon, 1_000L + LocationPolicy.GEOCODE_MIN_INTERVAL_MS - 1)
        )
    }

    @Test
    fun `수집 주기는 5초 30m (경로 기록용)`() {
        assertEquals(5_000L, LocationPolicy.UPDATE_INTERVAL_MS)
        assertEquals(30f, LocationPolicy.UPDATE_DISTANCE_M)
    }
}
