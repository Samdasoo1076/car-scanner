package com.leejimin.carscanner.core

/**
 * 홈 헤더 왼쪽 위 차량 이름의 우선순위.
 *
 * 연결 중에 VIN으로 판별한 차량([detected])이 있으면 그것을, 없거나 연결 해제(IDLE) 상태면
 * 설정에 저장된 이름([prefsVehicleName], 지민님의 "기아 더 뉴 모닝 (TA) 1.0")을 보여 준다.
 * VIN을 못 읽는 구형 차·클론 어댑터에서도 저장 이름이 그대로 남도록 한다.
 */
object HeaderTitle {
    const val FALLBACK = "내 차"

    fun forStatus(detectedVehicle: String, prefsVehicleName: String): String {
        val detected = detectedVehicle.trim()
        if (detected.isNotEmpty()) return detected
        val saved = prefsVehicleName.trim()
        return saved.ifEmpty { FALLBACK }
    }
}
