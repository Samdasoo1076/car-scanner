# 검증 기록 — Car Scanner 1.2.5 (feat/cluster-ui)

빌드 환경: Linux 컨테이너, JDK 17.0.21.1+2, Android SDK Platform 35, build-tools 35.0.0,
Kotlin 컴파일러 2.0.21 (`work/airpods-battery/.tools` 공유). **실기기·에뮬레이터·차량 ECU 없음**
(이 SDK에는 emulator·platform-tools가 없습니다).

1.2.5 = 1.2.4(`f11cd9f`) 위에 데모 총 주행거리(92,810km) 오염 버그를 막은 판입니다.
① 데모 세션에서는 `Vehicle.snapshot()`이 `odometerStartKm`·`measuredOdometerKm`을 모두 `null`로 넘기고,
`enqueueTrip()`·`publishOdometer()`가 `prefs.odometerBase`를 갱신하지 않으며, 데모 연결을 닫으면
메모리의 `odometerKm`도 비웁니다.
② `core/OdometerGuard.kt`(순수 Kotlin)가 ① 기존 기준값이 데모 고정값 `92,810`이면 실차 OBD 실측값이
더 작아도(예: `82,405`) 즉시 교체하고 `odometerSynced`가 92,810이면 -1로 되돌림, ② 정상 기준값이면
더 큰 실측값만 받고 작은 이상값은 무시, ③ 데모(`demo = true`)는 모든 경로에서 저장 차단,
④ 사용자가 차계부에서 직접 저장한 값은 작아도 덮어쓰기를 보장합니다.
③ `MainActivity.onCreate()`와 실차 `Vehicle.connect()`는 사용자 직접 저장(`odometer_user_saved`)도
실차 OBD 실측 이력(`odometer_obd_measured`)도 없는 92,810을 오염값으로 보고 -1로 정리합니다.
진짜 차가 우연히 92,810km인 경우는 두 표시 중 하나가 있어 지워지지 않습니다.
④ `ClusterPage.refreshSlow()`·`CarBookPage.odoText()`는 `OdometerGuard.displayKm()`으로 표시값을 정해,
데모에선 데모 값만 보여 주고 실차에선 실측값 → 신뢰할 수 있는 저장값 → 서버 값 순으로 보여 주며
오염된 92,810은 숨깁니다.
1.2.4의 `SppConnect`·`ReconnectGate`·`TransportChoice.kindForDeviceName`과 1.2.3의 VIN 차종 자동 판별·
제조사별 DTC·배기량·`7C6` 분기, 1.2.2 이하 코드는 그대로입니다.

## 1. 빌드

```
python3 scripts/build-apk.py
1/6 Compile Android resources
2/6 Compile application
3/6 Compile and run unit tests
JUnit version 4.13.2
Time: 11.399
OK (323 tests)
4/6 Convert application to DEX
5/6 Align and sign APK
6/6 Verify APK
Verifies
Verified using v1 scheme (JAR signing): false
Verified using v2 scheme (APK Signature Scheme v2): true
Verified using v3 scheme (APK Signature Scheme v3): true
Verified using v3.1 scheme (APK Signature Scheme v3.1): false
Verified using v4 scheme (APK Signature Scheme v4): false
Verified for SourceStamp: false
Number of signers: 1
Created /workspace/work/car-scanner/dist/app-debug.apk (1010068 bytes)
```

서명은 기존 `keystore/debug.keystore`(`CN=Android Debug`)를 그대로 써서 1.0.0~1.2.4 위에 덮어 설치할 수 있습니다.

## 2. 단위 테스트 (JUnit 4.13.2)

```
JUnit version 4.13.2
OK (323 tests)
```

1.2.5에서 **30건을 새로 추가**했습니다(1.2.4의 293건 + 30건 = 323건).

| 테스트 클래스 | 건수 | 검증 내용 |
| --- | --- | --- |
| **`OdometerGuardTest`** | 30 | 데모 모드에서 `odometerBase` 갱신·오염 교체·시작 정리 모두 차단(데모 고정값이 `DemoVehicle` 계기판 `22 B0 02` 응답과 같은 92,810인지도 확인), 오염된 기준값 92,810이 실측 82,405(더 작음)로 즉시 교체 + `synced` 92,810도 -1로 리셋, 실차 OBD가 정말 92,810을 읽은 경우 `obdMeasured`로 신뢰, 정상 82,405→82,450 갱신·80,000 이상값 무시·같은 값 무변화·첫 실측값 채움·범위 밖/`null` 무시, 사용자 직접 저장(`applyUserSave`·`afterSave(manual=true)`)은 작아도 덮어쓰기, OBD 자동 저장(`manual=false`)은 정상 기준값을 낮추지 않음, 시작 정리가 오염값만 비우고 사용자 저장·실차 OBD 확인 92,810은 유지, 데모 스냅샷은 시작값·실측값 모두 `null`이라 `TripSnapshots.build` 결과에 92,810이 실리지 않음, 실차 스냅샷은 실측값 우선·오염된 시작값 제외, 데모 `enqueueTrip`(`applyTripSnapshot`)는 저장값 무변화, 화면 표시(`displayKm`)는 데모에선 데모 값만·실차에선 실측→저장값·오염된 저장값/대시보드 값은 숨김, 서버 대시보드/업로드 응답의 92,810은 저장값에 옮기지 않고 `needsSync`는 오염된 `synced`를 미반영으로 계산 |

1.2.4 이하의 293건(`SppConnectTest` 7 · `ReconnectGateTest` 12 · `VinDecoderTest` 24 · `DtcDatabaseTest` 11 ·
`HeaderTitleTest` 4 · `ClusterOdometerTest` 28 · `TransportChoiceTest` 14 · `ProtocolTest`·`PidAndDtcTest`·
`AnalyticsTest`·`DemoSessionTest`·`CarSyncTest`·`DrivingLoopTest`·`KeepAliveTest`·`TripSyncTest`·`ThemeTest`·
`PlaceNameTest`·`TripHistoryTest`·`TripDatabaseTest`·`TripRouteTest`·`TripMapTest`·`TripExportTest` 193)은 그대로입니다.
기존 `TripSyncTest`가 92,810·92,811을 일반 값으로 쓰므로 `TripOdometerSync.shouldUpload()`의 판단 규칙은 바꾸지 않고,
오염된 `odometerSynced` 리셋을 `OdometerGuard` 쪽에서 처리했습니다.

실행 로그: `build/apk/unit-tests.txt`

**SQLite 파일 자체는 JVM에서 열지 못합니다.** 기준 빌더는 `android.jar` 스텁으로 컴파일한 뒤 일반 `JUnitCore`로
돌리므로 `SQLiteOpenHelper`/`ContentValues`가 `Stub!`입니다. 그래서 DB는 ① 스키마 SQL 계약, ② 저장 전에
계산되는 값(경로 점 필터·속도 색·구간·시각 문구·UUID·JSON)을 나눠 검증했습니다.
같은 이유로 `Prefs`·`MainActivity`·`ClusterPage`·`CarBookPage`·`CarSync`의 Android 호출부는 빌드 통과와 코드 검토로만 확인했고,
판단 규칙 전부는 순수 Kotlin `OdometerGuard`로 빼서 30건으로 검증했습니다.

## 3. 경로 지도 렌더 확인 (실기기 대신 스크립트로)

1.2.1에서 추가한 `scripts/check-map-html.py` 검증은 그대로입니다(1.2.5에서 지도 코드를 바꾸지 않았습니다).
`TripMapDialog.kt`의 실제 HTML 템플릿·스크립트를 뽑아 QuickJS + 기록형 가짜 Canvas로 실행해 확대 14,
출발·도착 핀, 다섯 단계 속도 색, 오프라인 격자 폴백을 확인합니다.

## 4. 매니페스트 / APK 검증 (`aapt dump badging`, `apksigner`)

```
package: name='com.leejimin.carscanner' versionCode='11' versionName='1.2.5' platformBuildVersionName='15' platformBuildVersionCode='35' compileSdkVersion='35' compileSdkVersionCodename='15'
sdkVersion:'26'  targetSdkVersion:'35'
uses-permission: BLUETOOTH(maxSdk 30) · BLUETOOTH_ADMIN(maxSdk 30) · ACCESS_FINE_LOCATION ·
                 ACCESS_COARSE_LOCATION · BLUETOOTH_SCAN(neverForLocation) · BLUETOOTH_CONNECT ·
                 INTERNET · ACCESS_NETWORK_STATE · FOREGROUND_SERVICE ·
                 FOREGROUND_SERVICE_CONNECTED_DEVICE · POST_NOTIFICATIONS
application-debuggable
```

- 권한은 1.2.0과 동일합니다(새 권한 없음).
- `apksigner verify --verbose`: v2·v3 서명 유효, 서명자 1명. `zipalign -c 4`: 정렬 정상.
- DEX 확인: 이번에 추가한 `OdometerGuard`(16회)·`odometer_user_saved`·`odometer_obd_measured`·
  `cleanPollutedOnStartup` 문자열이 `classes.dex`에 들어 있고, 1.2.3의 `VinDecoder`·1.2.4의 `SppConnect`·`ReconnectGate`가 유지됩니다.

### 산출물

| 항목 | 값 |
| --- | --- |
| APK | `/workspace/downloads/car-scanner-1.2.5-preview.apk` (1,010,068 bytes) |
| SHA-256 | `7b15f7f9c06769dfabbafe0ad2d373890b9299efafc01b150d83dbe17e582d67` |
| 소스 | `feat/cluster-ui` HEAD (1.2.5, 1.2.4 `f11cd9f` 위) |
| versionCode / versionName | 11 / 1.2.5 |
| 서명 | debug keystore (CN=Android Debug) — 1.2.4 위에 덮어 설치 가능 |

## 5. 검증하지 못한 것

- **1.2.5 수정의 실기기 확인**: 에뮬레이터·실기기·ELM327이 없어 1.2.4에서 오염된 실제 기기의 `SharedPreferences`가
  앱 시작/실차 연결에서 비워지는 모습과, 실차 OBD 82,405km가 저장·화면·가계부에 반영되는 모습은 확인하지
  못했습니다. 규칙(`OdometerGuard`)은 30건 단위 테스트로 검증했고, `Prefs`·`Vehicle`·`CarSync`·`MainActivity`·
  `ClusterPage`·`CarBookPage` 호출부는 빌드 통과와 코드 검토로만 확인했습니다.
- **서버 연동**: 지난 데모 업로드로 `money.leejimin.kr` 차량 총 주행거리가 92,810으로 저장됐을 수 있어,
  실차 실측값이 다시 올라갈 때 서버 `tools_car_odometer_save`/`tools_car_sync`가 더 작은 값(82,405)을
  받아들이는지는 실서버 호출 없이 확인하지 못했습니다(앱 쪽은 `odometerSynced`를 -1로 되돌려 재업로드를 시도합니다).
- **실기기 렌더링**: 에뮬레이터가 없어 지도 화면의 실제 픽셀, `WebView` 타일 로딩, 다크/라이트 테마 전환을
  눈으로 확인하지 못했습니다. 위 3번은 앱과 같은 HTML/JS를 별도 엔진에서 돌린 결과입니다.
- **실차 GPS 경로**: 실제 주행에서 5초·30m 간격 위치가 쌓이는지, 지하주차장·터널에서 점이 끊기는 모습은 미확인.
  데모 모드는 가상 경로라 실제 GPS 품질을 대변하지 않습니다.
- **배터리**: 연결 중 GPS 5초 주기로 인한 실제 소모는 측정하지 못했습니다(연결 해제 시 즉시 해제는 코드 경로 확인).
- **1.2.0 기록 이전**: `SharedPreferences` → SQLite 1회 이전은 코드 경로만 확인했습니다(실기기 데이터 없음).
- **경로 지도 업로드**: `trip_points`는 아직 서버로 올리지 않습니다(`route_synced = 0`, `TripExport`로 내보낼 수만 있음).
