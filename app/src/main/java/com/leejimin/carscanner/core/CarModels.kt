package com.leejimin.carscanner.core

/** 서버 JSON 값을 읽는 작은 도우미. 숫자는 Long/Double 어느 쪽으로 와도 받는다. */
object Values {
    fun map(value: Any?): Map<String, Any?> = value as? Map<String, Any?> ?: emptyMap()

    fun list(value: Any?): List<Any?> = value as? List<Any?> ?: emptyList()

    fun string(source: Map<String, Any?>, key: String): String? =
        when (val value = source[key]) {
            null -> null
            is String -> value
            is Number -> value.toString()
            else -> null
        }

    fun double(source: Map<String, Any?>, key: String): Double? = when (val value = source[key]) {
        is Double -> value
        is Long -> value.toDouble()
        is Int -> value.toDouble()
        is String -> value.toDoubleOrNull()
        else -> null
    }

    fun int(source: Map<String, Any?>, key: String): Int? = when (val value = source[key]) {
        is Long -> value.toInt()
        is Int -> value
        is Double -> value.toInt()
        is String -> value.toDoubleOrNull()?.toInt()
        else -> null
    }

    fun long(source: Map<String, Any?>, key: String): Long? = when (val value = source[key]) {
        is Long -> value
        is Int -> value.toLong()
        is Double -> value.toLong()
        is String -> value.toLongOrNull()
        else -> null
    }

    fun bool(source: Map<String, Any?>, key: String): Boolean? = when (val value = source[key]) {
        is Boolean -> value
        is Long -> value != 0L
        is Int -> value != 0
        is String -> value == "true" || value == "1"
        else -> null
    }

    fun objects(source: Map<String, Any?>, key: String): List<Map<String, Any?>> =
        list(source[key]).mapNotNull { it as? Map<String, Any?> }

    fun strings(source: Map<String, Any?>, key: String): List<String> =
        list(source[key]).mapNotNull { it as? String }
}

/**
 * 주행 중 모은 차량 컨디션.
 *
 * 배터리는 주행 중 본 전압의 최저(시동 걸 때)와 최고(충전 전압)를 남기고, 냉각수는 최고 온도를
 * 남긴다. 고장 코드는 화면에서 읽었거나 모니터 상태가 알려 준 개수를 쓴다.
 */
data class HealthSnapshot(
    val batteryMinV: Double? = null,
    val batteryChargeV: Double? = null,
    val coolantMaxC: Double? = null,
    val milOn: Boolean? = null,
    val incompleteCount: Int? = null,
    val dtcCount: Int = 0,
    val dtcCodes: List<String> = emptyList()
) {
    fun payload(): Map<String, Any?> = linkedMapOf(
        "batteryMinV" to batteryMinV,
        "batteryChargeV" to batteryChargeV,
        "coolantMaxC" to coolantMaxC,
        "milOn" to milOn,
        "incompleteCount" to incompleteCount,
        "dtcCodes" to dtcCodes
    )

    val batteryNote: String
        get() {
            val minimum = batteryMinV ?: return ""
            return when {
                minimum < 11.6 -> "시동 시 전압이 낮습니다. 배터리 점검이 필요해 보입니다."
                minimum < 12.0 -> "시동 시 전압이 조금 낮습니다."
                (batteryChargeV ?: 0.0) in 0.1..13.19 -> "주행 중 충전 전압이 낮습니다. 발전기·배선 점검을 권합니다."
                (batteryChargeV ?: 0.0) > 15.0 -> "충전 전압이 높습니다. 레귤레이터 점검을 권합니다."
                else -> "배터리 전압이 정상 범위입니다."
            }
        }

    companion object {
        fun from(source: Map<String, Any?>): HealthSnapshot = HealthSnapshot(
            batteryMinV = Values.double(source, "batteryMinV"),
            batteryChargeV = Values.double(source, "batteryChargeV"),
            coolantMaxC = Values.double(source, "coolantMaxC"),
            milOn = Values.bool(source, "milOn"),
            incompleteCount = Values.int(source, "incompleteCount"),
            dtcCount = Values.int(source, "dtcCount") ?: Values.strings(source, "dtcCodes").size,
            dtcCodes = Values.strings(source, "dtcCodes")
        )
    }
}

/** 서버로 보내는 주행 한 건. 저장소에 그대로 쌓아 두었다가 다시 보낸다. */
data class TripSnapshot(
    val clientId: String,
    val startedAt: String,
    val endedAt: String,
    val distanceKm: Double,
    val drivingSeconds: Int,
    val avgSpeedKmh: Double? = null,
    val maxSpeedKmh: Double? = null,
    val avgFuelKmL: Double? = null,
    val fuelLiters: Double? = null,
    val odometerKm: Int? = null,
    val source: String = "obd",
    val health: HealthSnapshot = HealthSnapshot()
) {
    fun payload(): Map<String, Any?> = linkedMapOf(
        "clientId" to clientId,
        "startedAt" to startedAt,
        "endedAt" to endedAt,
        "distanceKm" to round(distanceKm, 2),
        "drivingSeconds" to drivingSeconds,
        "avgSpeedKmh" to avgSpeedKmh?.let { round(it, 1) },
        "maxSpeedKmh" to maxSpeedKmh?.let { round(it, 1) },
        "avgFuelKmL" to avgFuelKmL?.let { round(it, 2) },
        "fuelLiters" to fuelLiters?.let { round(it, 3) },
        "odometerKm" to odometerKm,
        "dtcCount" to maxOf(health.dtcCount, health.dtcCodes.size),
        "dtcCodes" to health.dtcCodes,
        "source" to source,
        "health" to health.payload()
    )

    companion object {
        fun from(source: Map<String, Any?>): TripSnapshot? {
            val clientId = Values.string(source, "clientId") ?: return null
            val started = Values.string(source, "startedAt") ?: return null
            val ended = Values.string(source, "endedAt") ?: return null
            return TripSnapshot(
                clientId = clientId,
                startedAt = started,
                endedAt = ended,
                distanceKm = Values.double(source, "distanceKm") ?: 0.0,
                drivingSeconds = Values.int(source, "drivingSeconds") ?: 0,
                avgSpeedKmh = Values.double(source, "avgSpeedKmh"),
                maxSpeedKmh = Values.double(source, "maxSpeedKmh"),
                avgFuelKmL = Values.double(source, "avgFuelKmL"),
                fuelLiters = Values.double(source, "fuelLiters"),
                odometerKm = Values.int(source, "odometerKm"),
                source = Values.string(source, "source") ?: "obd",
                health = HealthSnapshot.from(Values.map(source["health"]))
            )
        }
    }
}

internal fun round(value: Double, digits: Int): Double {
    if (value.isNaN() || value.isInfinite()) return 0.0
    var factor = 1.0
    repeat(digits) { factor *= 10 }
    return Math.round(value * factor) / factor
}

// ------------------------------------------------------------------ 차계부 화면 모델

data class CarVehicle(val id: Long, val name: String, val plate: String) {
    companion object {
        fun from(source: Map<String, Any?>): CarVehicle? {
            val id = Values.long(source, "id") ?: return null
            return CarVehicle(id, Values.string(source, "name") ?: "내 차", Values.string(source, "plate") ?: "")
        }
    }
}

data class FuelFill(
    val id: Long,
    val date: String,
    val amount: Double,
    val liters: Double?,
    val odometer: Int?,
    val kmL: Double?,
    val wonPerKm: Double?,
    val pricePerLiter: Double?
)

data class FuelStats(
    val fills: List<FuelFill> = emptyList(),
    val averageKmL: Double? = null,
    val wonPerKm: Double? = null,
    val totalLiters: Double = 0.0,
    val totalAmount: Double = 0.0,
    val averagePricePerLiter: Double? = null
)

data class ExpenseKind(val kind: String, val label: String, val total: Double, val count: Int)

data class ExpenseSummary(
    val month: String = "",
    val total: Double = 0.0,
    val yearTotal: Double = 0.0,
    val byKind: List<ExpenseKind> = emptyList(),
    val series: List<Pair<String, Double>> = emptyList()
)

data class MaintenanceItem(
    val id: Long,
    val item: String,
    val name: String,
    val intervalKm: Int?,
    val intervalMonths: Int?,
    val lastReplacedOn: String?,
    val lastOdometerKm: Int?,
    val active: Boolean,
    val state: String,
    val remainingKm: Int?,
    val remainingDays: Int?,
    val dueKm: Int?,
    val dueDate: String?,
    val revision: String
) {
    val stateLabel: String
        get() = when (state) {
            "due" -> "교체 시기"
            "soon" -> "곧 교체"
            "ok" -> "정상"
            "off" -> "사용 안 함"
            else -> "기록 없음"
        }

    fun detail(): String {
        val parts = ArrayList<String>()
        intervalKm?.let { parts.add("${String.format("%,d", it)}km마다") }
        intervalMonths?.let { parts.add("${it}개월마다") }
        remainingKm?.let { parts.add(if (it >= 0) "남은 ${String.format("%,d", it)}km" else "${String.format("%,d", -it)}km 초과") }
        remainingDays?.let { parts.add(if (it >= 0) "남은 ${it}일" else "${-it}일 초과") }
        if (parts.isEmpty()) lastOdometerKm?.let { parts.add("마지막 ${String.format("%,d", it)}km") }
        return parts.joinToString(" · ")
    }
}

data class TripSummaryItem(
    val id: Long,
    val startedAt: String,
    val summary: String,
    val distanceKm: Double,
    val dtcCount: Int,
    val health: HealthSnapshot?
)

data class TripMonth(
    val count: Int = 0,
    val distanceKm: Double = 0.0,
    val drivingSeconds: Int = 0,
    val fuelLiters: Double = 0.0
)

data class CarDashboard(
    val vehicle: CarVehicle,
    val month: String,
    val odometer: Int?,
    val fuel: FuelStats,
    val expenses: ExpenseSummary,
    val maintenance: List<MaintenanceItem>,
    val trips: List<TripSummaryItem>,
    val tripMonth: TripMonth,
    val health: HealthSnapshot?,
    val autoLink: Boolean,
    val settingsRevision: String
)

object CarBookParser {

    fun parse(raw: String): CarDashboard = parse(Json.parseObject(raw))

    fun parse(root: Map<String, Any?>): CarDashboard {
        val vehicle = CarVehicle.from(Values.map(root["vehicle"]))
            ?: throw IllegalArgumentException("차량 정보를 읽을 수 없습니다.")
        val fuelRoot = Values.map(root["fuel"])
        val expenseRoot = Values.map(root["expenses"])
        val settings = Values.map(root["settings"])
        val tripsRoot = Values.map(root["trips"])
        val tripMonthRoot = Values.map(tripsRoot["month"])
        return CarDashboard(
            vehicle = vehicle,
            month = Values.string(root, "month") ?: "",
            odometer = Values.int(root, "odometer"),
            fuel = FuelStats(
                fills = Values.objects(fuelRoot, "fills").map { fill(it) },
                averageKmL = Values.double(fuelRoot, "averageKmL"),
                wonPerKm = Values.double(fuelRoot, "wonPerKm"),
                totalLiters = Values.double(fuelRoot, "totalLiters") ?: 0.0,
                totalAmount = Values.double(fuelRoot, "totalAmount") ?: 0.0,
                averagePricePerLiter = Values.double(fuelRoot, "averagePricePerLiter")
            ),
            expenses = ExpenseSummary(
                month = Values.string(expenseRoot, "month") ?: "",
                total = Values.double(expenseRoot, "total") ?: 0.0,
                yearTotal = Values.double(expenseRoot, "yearTotal") ?: 0.0,
                byKind = Values.objects(expenseRoot, "byKind").map {
                    ExpenseKind(
                        kind = Values.string(it, "kind") ?: "other",
                        label = Values.string(it, "label") ?: "기타",
                        total = Values.double(it, "total") ?: 0.0,
                        count = Values.int(it, "count") ?: 0
                    )
                },
                series = Values.objects(expenseRoot, "series").map {
                    (Values.string(it, "month") ?: "") to (Values.double(it, "total") ?: 0.0)
                }
            ),
            maintenance = Values.objects(root, "maintenance").map { maintenanceItem(it) },
            trips = Values.objects(tripsRoot, "items").map {
                TripSummaryItem(
                    id = Values.long(it, "id") ?: 0,
                    startedAt = Values.string(it, "startedAt") ?: "",
                    summary = Values.string(it, "summary") ?: "",
                    distanceKm = Values.double(it, "distanceKm") ?: 0.0,
                    dtcCount = Values.int(it, "dtcCount") ?: 0,
                    health = Values.map(it["health"]).takeIf { h -> h.isNotEmpty() }?.let { h -> HealthSnapshot.from(h) }
                )
            },
            tripMonth = TripMonth(
                count = Values.int(tripMonthRoot, "count") ?: 0,
                distanceKm = Values.double(tripMonthRoot, "distanceKm") ?: 0.0,
                drivingSeconds = Values.int(tripMonthRoot, "drivingSeconds") ?: 0,
                fuelLiters = Values.double(tripMonthRoot, "fuelLiters") ?: 0.0
            ),
            health = Values.map(root["health"]).takeIf { it.isNotEmpty() }?.let { HealthSnapshot.from(it) },
            autoLink = Values.bool(settings, "autoLink") ?: true,
            settingsRevision = Values.string(settings, "revision") ?: ""
        )
    }

    private fun fill(source: Map<String, Any?>) = FuelFill(
        id = Values.long(source, "id") ?: 0,
        date = Values.string(source, "date") ?: "",
        amount = Values.double(source, "amount") ?: 0.0,
        liters = Values.double(source, "liters"),
        odometer = Values.int(source, "odometer"),
        kmL = Values.double(source, "kmL"),
        wonPerKm = Values.double(source, "wonPerKm"),
        pricePerLiter = Values.double(source, "pricePerLiter")
    )

    fun maintenanceItem(source: Map<String, Any?>) = MaintenanceItem(
        id = Values.long(source, "id") ?: 0,
        item = Values.string(source, "item") ?: "custom",
        name = Values.string(source, "name") ?: "소모품",
        intervalKm = Values.int(source, "intervalKm"),
        intervalMonths = Values.int(source, "intervalMonths"),
        lastReplacedOn = Values.string(source, "lastReplacedOn"),
        lastOdometerKm = Values.int(source, "lastOdometerKm"),
        active = Values.bool(source, "active") ?: true,
        state = Values.string(source, "state") ?: "unknown",
        remainingKm = Values.int(source, "remainingKm"),
        remainingDays = Values.int(source, "remainingDays"),
        dueKm = Values.int(source, "dueKm"),
        dueDate = Values.string(source, "dueDate"),
        revision = Values.string(source, "revision") ?: ""
    )
}
