# 검증 기록 — Car Scanner 1.1.3

빌드 환경: Linux 컨테이너, JDK 17.0.21.1+2, Android SDK Platform 35, build-tools 35.0.0,
Kotlin 컴파일러 2.0.21 (`work/airpods-battery/.tools` 공유). 실기기·에뮬레이터·차량 ECU 없음.

## 1. 빌드

```
python3 scripts/build-apk.py
1/6 Compile Android resources
2/6 Compile application
3/6 Compile and run unit tests
4/6 Convert application to DEX
5/6 Align and sign APK
6/6 Verify APK
Verifies
Verified using v2 scheme (APK Signature Scheme v2): true
Verified using v3 scheme (APK Signature Scheme v3): true
Number of signers: 1
Created /workspace/work/car-scanner/dist/app-debug.apk (952724 bytes)
```

저장소에 Gradle wrapper(`gradlew`)가 없고 이 컨테이너에는 Gradle 배포본이 없어
`./gradlew testDebugUnitTest assembleDebug`는 실행할 수 없습니다. 대신 저장소의 기준 빌더인
`scripts/build-apk.py`가 **같은 소스**(`app/src/main`, `app/src/test`)를 Kotlin 2.0.21로 컴파일하고
같은 JUnit 4.13.2 테스트를 실행한 뒤 DEX·정렬·서명까지 수행합니다(결과 APK는 Gradle debug APK와 동일 구성).

서명은 기존 `keystore/debug.keystore`(`CN=Android Debug`)를 그대로 사용했습니다 — 1.0.0~1.1.2를 덮어
설치할 수 있습니다.

## 2. 단위 테스트 (JUnit 4.13.2)

```
JUnit version 4.13.2
......................................................................................................................................................
Time: 10.088

OK (150 tests)
```

| 테스트 클래스 | 검증 내용 |
| --- | --- |
| `ProtocolTest` (18) | hex 파싱/포맷, 에코·`SEARCHING...`·NUL·`?`·`BUS INIT` 정리, ATRV 전압 파싱, 단일/다중 ECU 프레임, `0:`/`014` 프리픽스, ISO-TP 멀티프레임(VIN), DTC 페이로드, 프리즈 프레임 프레임 번호 |
| `PidAndDtcTest` (25) | RPM·속도·냉각수·부하·MAF·MAP·흡기온·스로틀·점화시기·연료트림·전압·연료량·연료소모율·가동시간·주행거리 디코딩, 지원 비트맵 인코딩/디코딩 왕복, DTC 문자(P/C/B/U) 변환, 0 종료 처리, 사전 100개 이상 확인 |
| `AnalyticsTest` (16) | MAF 연비, Speed-Density 공기량(998cc, 3000 RPM에서 22~29 g/s), 연비 km/L·L/100km, 출력 추정, 트립 누적(60 km/h 1시간 → 60 km, 5 L, 12 km/L), 가속 타이머 0-60/0-100/200m/400m, 준비 상태(MIL·PASS/INC/N/A) |
| `DemoSessionTest` (13) | 데모 ELM327 AT 응답, 광고 PID와 실제 응답 일치, 모든 광고 PID 디코딩, 프리즈 프레임 스냅샷, 멀티프레임 VIN, Mode 04 후 코드/MIL 소거, 세션 초기화·PID·DTC·VIN·프리즈 통합, 에코/NUL/`?`를 뿜는 클론에서도 초기화 성공, `SEARCHING...` 뒤 늦게 오는 응답과 180 ms 간격 ISO-TP 프레임 대기 |
| `CarSyncTest` (13) | JSON 인코더·파서 왕복/이스케이프/뒤따르는 문자 거부, 주행 스냅샷, 서버 전송 본문, 배터리·냉각수·MIL·DTC 누적, 로컬 대기열 중복 방지·한도·깨진 저장값, 차계부 응답 해석, 서버 주소 정규화 |
| `DrivingLoopTest` (9) | 46초 주행 루프의 공회전/가속/정속/제동 속도 구간, 냉각수 워밍업, MAF·연비 현실성, UI가 쓰는 필수 PID 존재, 헤더 바이트(0x43)가 데이터에 섞인 DTC 응답 |
| `ClusterOdometerTest` (25, **1.1.3 확장**) | 기존 `62 B0 02` 싱글/멀티프레임·`ATH1` 헤더·`0:`/`1:` 줄 번호 파싱·범위 검증에 더해, `ATSH 7C6` → `ATFCSH 7C6`·`ATFCSD 300000`·`ATFCSM 1` → `22B002` 순서, 클론의 `?` 무시, 응답 없을 때 `ATFCSM 0` 후 1회 재시도, 7E0 폴백 `22ED03`(오프셋 49..52 ÷1000)와 `2103`(오프셋 57..60 ÷1000) 파싱, 7E0 응답 길이(53/61바이트 이상·128 이하)와 km 범위 엄격 거부, 성공/실패/헤더 거절 시 `ATFCSM 0`→`ATSH 7DF`(필요 시 `ATD`+`ATE0/ATL0/ATS0/ATH0`) 복구, 진단용 `lastResult`/`lastRawReply`에 7C6·7E0 시도 기록, 데모 차량 `ATFC*` 응답 |
| `KeepAliveTest` (21) | 폴링 모드 판단(화면 있음/녹화 중 → 전체, 화면 없음 + 연결 유지 → 백그라운드, 둘 다 없음 → 대기), 백그라운드 주기, 핵심 PID(`0x0C`·`0x0D`·`0x05`)와 연비 입력 필터링, 알림 문구가 **RPM·전압만**, 갱신 스로틀(1초 1회), 2분 침묵 시 연결 정리(`isStale`), 데모 ELM327로 백그라운드 읽기 순서 실행 |
| `TripSyncTest` (10, **1.1.3 신규**) | 주행 중 OBD로 실측한 총 주행거리(`measuredOdometerKm`)가 `시작값+주행거리`보다 우선, 실측이 없으면 시작값+주행거리, 실측이 범위 밖(0·3,000,000)이면 계산값 폴백, 알 수 있는 값이 없으면 null, `tools_car_sync` 페이로드에 운행 거리(`distanceKm`)·실측 `odometerKm`·주행 시간·평균 연비가 함께 실림, 총 주행거리 단건 업로드 판단(`TripOdometerSync.shouldUpload`: 미반영 `synced=-1`이거나 더 크면 업로드, 이미 반영/더 낮음·자동 업로드 꺼짐·가계부 미연결·차량 미선택·데모·범위 밖은 거부) |

실행 로그: `build/apk/unit-tests.txt`

## 3. 매니페스트 / 서비스 검증 (`aapt dump`)

```
package: name='com.leejimin.carscanner' versionCode='5' versionName='1.1.3'
sdkVersion:'26'  targetSdkVersion:'35'
uses-permission: name='android.permission.FOREGROUND_SERVICE'
uses-permission: name='android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE'
uses-permission: name='android.permission.POST_NOTIFICATIONS'
```

```
E: service (line=48)
  A: android:name=".core.VehicleKeepAliveService"
  A: android:exported=(type 0x12)0x0
  A: android:foregroundServiceType=(type 0x11)0x10   # 0x10 = connectedDevice
```

## 4. APK 검증

```
$ apksigner verify --verbose downloads/car-scanner-1.1.3.apk
Verifies
Verified using v1 scheme (JAR signing): false
Verified using v2 scheme (APK Signature Scheme v2): true
Verified using v3 scheme (APK Signature Scheme v3): true
Number of signers: 1
```

- 파일: `work/car-scanner/dist/app-debug.apk` → `downloads/car-scanner-1.1.3.apk`
- 크기: 952,724 바이트
- SHA-256: `aae39704f85f02d4afe7397253ffd342b4084dc11d06d680e3de686b5b2780ce`

## 5. 1.1.3 변경 확인

### 총 주행거리 조회 (`ClusterOdometer.kt`, `DemoVehicle.kt`)

- `ATSH 7C6` 다음에 `ATFCSH 7C6` → `ATFCSD 300000` → `ATFCSM 1`을 순서대로 보내고 `22B002`를 조회한다.
  클론이 `?`를 돌려줘도 무시하고 진행한다. 응답이 없으면 `ATFCSM 0`으로 되돌린 뒤 한 번 더 조회한다.
- 7C6에서 못 읽었을 때만 `ATSH 7E0`(+Flow Control)으로 `22ED03`(오프셋 49..52, 32-bit BE ÷1000)과
  `2103`(오프셋 57..60, 32-bit BE ÷1000)을 시도한다. payload 길이(≥오프셋+4, ≤128)와 km 범위를 엄격히 검증한다.
- `finally`에서 항상 `ATFCSM 0` → `ATSH 7DF`. 복구가 두 번 실패하면 `ATD` + `ATE0/ATL0/ATS0/ATH0`.
- `ClusterOdometer.lastResult`(7C6 성공/실패와 7E0 시도 요약)와 `lastRawReply`(시도별 원본 응답)를 남기고,
  `Elm327Session.diagnostics()`에 원본 응답 줄을 추가했다.
- `DemoVehicle`은 `ATFCSH/ATFCSD/ATFCSM`에 `OK`를 돌려줘 데모·기존 테스트가 깨지지 않는다.

### 주행 종료 동기화 (`Vehicle.kt`, `TripHealth.kt`, `Prefs.kt`, `CarSync.kt`, `MainActivity.kt`, `CarBookActivity.kt`)

- `TripSnapshots.build(measuredOdometerKm=…)`: 이번 세션에 OBD로 읽은 `Vehicle.odometerKm`이 유효하면
  `snapshot.odometerKm`에 우선 반영, 없으면 `prefs.odometer()+distance`.
- 어댑터를 그냥 뽑아 `fail()`이 불려도 **`VehicleKeepAliveService.stop()`·ERROR 상태 전파보다 먼저**
  `queueFinishedTrip()`으로 대기열 등록과 업로드 스레드를 시작하고 최대 3초(`UPLOAD_GRACE_MS`) 기다린다.
  `stopInternal()`(해제 버튼·재연결)도 같은 순서이며, 메인 스레드에서는 기다리지 않는다.
- `trip.distanceKm >= 0.05`: `SyncQueue`에 주행 JSON(`distanceKm`, 실측 우선 `odometerKm`, 시간·연비 등)을 넣고
  연결돼 있으면 `CarSync.uploadPending` → 서버 `tools_car_sync`(주행 저장 + `car_odometer_set`).
- `trip.distanceKm < 0.05`: 이번 연결에서 읽은 `odometerKm`이 있고 `autoUpload && moneyToken && carVehicleId>0 && !demo`이며
  서버 반영값(`Prefs.odometerSynced`)보다 크거나 올린 적 없으면 `CarSync.saveOdometer()`로 총 주행거리 단건 갱신.
- 업로드 성공 시 `CarSync.uploadPending`이 주행 JSON의 `odometerKm`으로 `odometerSynced`를 갱신한다.
  `saveOdometer`·`dashboard`도 `odometerSynced`를 맞춘다.
- 실패 시 대기열은 그대로 남고, `MainActivity.onResume` / `CarBookActivity` 진입·재개 / 다음 `Vehicle.connect()`
  에서 `CarSync.uploadPending()`과 `CarSync.syncOdometerIfBehind()`를 자동 실행한다.
  `CarBookActivity.load()`는 대기열을 먼저 올린 뒤 `tools_car_dashboard`를 부른다.

## 6. 미검증 / 제한 (정직한 보고)

1. **실차 ECU 연동 미검증** — 실제 2016 모닝과 알리 ELM327 클론이 없어 7C6 Flow Control 명시·7E0 폴백의 실제 응답은
   확인하지 못했습니다. 프로토콜 명령 순서·파싱·복구·진단 기록은 가짜 ELM327 전송 계층과 데모 차량으로만 시험했습니다.
   `22 ED 03`(49..52) / `2103`(57..60) 오프셋은 브리프의 값을 그대로 따랐고 실제 응답 길이는 미확인입니다.
2. **주행 종료 자동 업로드 실런타임 미검증** — `fail()` 경로에서 서비스 종료 전 업로드 대기, 방전 방지용 어댑터 탈거 후
   대기열 보존·앱 재진입 시 자동 재전송은 코드 경로와 단위 테스트(스냅샷·판단 규칙)로만 확인했고,
   실기기 네트워크·도즈·포그라운드 서비스 제약 아래에서 직접 실행해 보지 못했습니다.
3. **서버 `money.leejimin.kr` 실연동 미검증** — `tools_car_sync`가 주행 저장과 함께 차량 총 주행거리를
   `car_odometer_set`으로 갱신한다는 전제와 `tools_car_odometer_save` 응답 형식은 기존 코드·서버 계약을 따랐고
   이 환경에서 서버 호출은 하지 않았습니다.
4. **BLE/Wi-Fi 어댑터, CSV 내보내기, 알림·서비스 런타임** — 컴파일·DEX·서명까지만 확인했습니다.
