# 검증 기록 — Car Scanner 1.2.4 (feat/cluster-ui)

빌드 환경: Linux 컨테이너, JDK 17.0.21.1+2, Android SDK Platform 35, build-tools 35.0.0,
Kotlin 컴파일러 2.0.21 (`work/airpods-battery/.tools` 공유). **실기기·에뮬레이터·차량 ECU 없음**
(이 SDK에는 emulator·platform-tools가 없습니다).

1.2.4 = 1.2.3(`1addb97`) 위에 블루투스 연결 간헐 실패 버그 3건을 고친 판입니다.
① `core/SppConnect.kt`가 "SPP_UUID 소켓 생성 + `connect()`"를 한 시도로 묶어, `connect()` 실패에서도
실패 소켓을 닫고 350ms 뒤(인터럽트 시 즉시 중단) 리플렉션 채널 1 소켓으로 폴백합니다
(`BluetoothClassicTransport.connect()`가 이 헬퍼를 씁니다).
② `core/ReconnectGate.kt`가 새 연결 워커 스레드에서 이전 워커 종료를 최대 1500ms 기다리고,
직전 소켓 해제 시각 기준 최소 350ms 쿨다운이 남았으면 남은 시간만 기다립니다. 메인(UI) 스레드는 기다리지 않으며
`generation != myGeneration` 이면 즉시 중단합니다(`Vehicle.connect()`/`stopInternal()`/`fail()`/`releaseSession()`).
③ `TransportChoice.kindForDeviceName()`이 `BLE` 포함 여부로 `BLE`/`CLASSIC`을 양방향으로 정하고,
`DiagPage.renderDevices()`의 기기 선택 `onClick`이 `prefs.transport`와 화면 `kind`를 함께 갱신합니다.
1.2.3의 VIN 차종 자동 판별·제조사별 DTC·배기량·`7C6` 분기와 1.2.2의 데모 고정 수정은 그대로입니다.

## 1. 빌드

```
python3 scripts/build-apk.py
1/6 Compile Android resources
2/6 Compile application
3/6 Compile and run unit tests
JUnit version 4.13.2
Time: 11.598
OK (293 tests)
4/6 Convert application to DEX
5/6 Align and sign APK
6/6 Verify APK
Verifies
Verified using v2 scheme (APK Signature Scheme v2): true
Verified using v3 scheme (APK Signature Scheme v3): true
Number of signers: 1
Created /workspace/work/car-scanner/dist/app-debug.apk (1005972 bytes)
```

서명은 기존 `keystore/debug.keystore`(`CN=Android Debug`)를 그대로 써서 1.0.0~1.2.3 위에 덮어 설치할 수 있습니다.

## 2. 단위 테스트 (JUnit 4.13.2)

```
JUnit version 4.13.2
OK (293 tests)
```

1.2.4에서 **23건을 새로 추가**했습니다(1.2.3의 270건 + 23건 = 293건).

| 테스트 클래스 | 건수 | 검증 내용 |
| --- | --- | --- |
| **`SppConnectTest`** | 7 | 기본 폴백 대기 350ms, 표준 SPP 성공 시 폴백·대기 없음, 표준 소켓 생성 실패 → 350ms 뒤 채널 1, **표준 `connect()` 실패 → 실패 소켓 close → 350ms 대기 → 채널 1 open+connect 순서**, 두 시도 모두 실패 시 양쪽 소켓 close + 두 원인 담은 `IOException`, 채널 1 소켓 생성 실패, 폴백 대기 중 인터럽트 시 채널 1을 열지 않고 즉시 종료(<250ms) |
| **`ReconnectGateTest`** | 12 | 기본값 1500ms/350ms, 이전 워커·해제 시각 없으면 즉시 통과, 살아 있는 이전 워커가 끝날 때까지 대기, 제한 시간 안에 안 끝나면 제한 시간만 대기하고 진행, 해제 직후 쿨다운 350ms 전체 대기, 지난 시간만큼 남은 시간만 대기(150ms), 쿨다운 경과 시 무대기, 이전 워커를 기다린 시간도 쿨다운에 반영, 이미 교체(`isCurrent=false`)면 이전 워커를 기다리지 않고 즉시 false, 워커 대기 후 교체됐으면 쿨다운 없이 false, 쿨다운 대기 중 인터럽트 시 즉시 종료(<250ms), 자기 자신이 이전 워커여도 교착 없음 |
| **`TransportChoiceTest`**(추가 4건) | 14 | 이름에 `BLE` 포함(대소문자 무관) → BLE, 일반 SPP(`OBD2`·`OBDII`·`V-LINK`·빈 이름) → CLASSIC, BLE 기기 선택 뒤 SPP 기기를 다시 누르면 CLASSIC으로 복귀하고 `headerConnect`도 CLASSIC, `persisted()` 저장 문자열과 일치 |

1.2.3 이하의 270건(`VinDecoderTest` 24 · `DtcDatabaseTest` 11 · `HeaderTitleTest` 4 · `ClusterOdometerTest` 28 ·
`ProtocolTest`·`PidAndDtcTest`·`AnalyticsTest`·`DemoSessionTest`·`CarSyncTest`·`DrivingLoopTest`·`KeepAliveTest`·
`TripSyncTest`·`ThemeTest` 150 · `PlaceNameTest` 8 · `LocationPolicyTest` 7 · `TripHistoryTest` 10 ·
`TripDatabaseTest` 8 · `TripRouteTest` 11 · `TripMapTest` 13 · `TripExportTest` 5 · `TransportChoiceTest` 기존 10)은 그대로입니다.
1.2.3의 42건은 `VinDecoderTest` 24, `DtcDatabaseTest` 11, `HeaderTitleTest` 4, `ClusterOdometerTest` 추가 3건입니다.

실행 로그: `build/apk/unit-tests.txt`

**SQLite 파일 자체는 JVM에서 열지 못합니다.** 기준 빌더는 `android.jar` 스텁으로 컴파일한 뒤 일반 `JUnitCore`로
돌리므로 `SQLiteOpenHelper`/`ContentValues`가 `Stub!`입니다. 그래서 DB는 ① 스키마 SQL 계약, ② 저장 전에
계산되는 값(경로 점 필터·속도 색·구간·시각 문구·UUID·JSON)을 나눠 검증했습니다.

## 3. 경로 지도 렌더 확인 (실기기 대신 스크립트로)

1.2.1에서 추가한 `scripts/check-map-html.py` 검증은 그대로입니다(1.2.4에서 지도 코드를 바꾸지 않았습니다).
`TripMapDialog.kt`의 실제 HTML 템플릿·스크립트를 뽑아 QuickJS + 기록형 가짜 Canvas로 실행해 확대 14,
출발·도착 핀, 다섯 단계 속도 색, 오프라인 격자 폴백을 확인합니다.

## 4. 매니페스트 / APK 검증 (`aapt dump badging`, `apksigner`)

```
package: name='com.leejimin.carscanner' versionCode='10' versionName='1.2.4' platformBuildVersionName='15' platformBuildVersionCode='35' compileSdkVersion='35' compileSdkVersionCodename='15'
sdkVersion:'26'  targetSdkVersion:'35'
uses-permission: BLUETOOTH(maxSdk 30) · BLUETOOTH_ADMIN(maxSdk 30) · ACCESS_FINE_LOCATION ·
                 ACCESS_COARSE_LOCATION · BLUETOOTH_SCAN(neverForLocation) · BLUETOOTH_CONNECT ·
                 INTERNET · ACCESS_NETWORK_STATE · FOREGROUND_SERVICE ·
                 FOREGROUND_SERVICE_CONNECTED_DEVICE · POST_NOTIFICATIONS
application-debuggable
```

- 권한은 1.2.0과 동일합니다(새 권한 없음).
- `apksigner verify --verbose`: v2·v3 서명 유효, 서명자 1명. `zipalign -c 4`: 정렬 정상.
- DEX 확인: 이번에 추가한 `SppConnect`(3회)·`ReconnectGate`(3회)·`TransportChoice.kindForDeviceName`(1회) 문자열이
  `classes.dex`에 들어 있고, 1.2.3의 `VinDecoder`·`DtcDatabase` 등 기존 클래스가 유지됩니다.

### 산출물

| 항목 | 값 |
| --- | --- |
| APK | `/workspace/downloads/car-scanner-1.2.4-preview.apk` (1,005,972 bytes) |
| SHA-256 | `9136e68dcf8e089cf5c61b57ee13a8f50f08e16f513c6490b14d00c4d442bbd6` |
| 소스 | `feat/cluster-ui` HEAD (1.2.4, 1.2.3 `1addb97` 위) |
| versionCode / versionName | 10 / 1.2.4 |
| 서명 | debug keystore (CN=Android Debug) — 1.2.3 위에 덮어 설치 가능 |

## 5. 검증하지 못한 것

- **1.2.4 수정의 실기기 확인**: 에뮬레이터·실기기·ELM327이 없어 실제 어댑터와의 재연결·채널 1 폴백은 확인하지
  못했습니다. 규칙(`SppConnect`·`ReconnectGate`)은 순수 Kotlin 헬퍼로 분리해 단위 테스트 19건으로 검증했고,
  `BluetoothClassicTransport.connect()`·`Vehicle`·`DiagPage.renderDevices()` 호출부는 코드 검토로만 확인했습니다.
- **실기기 렌더링**: 에뮬레이터가 없어 지도 화면의 실제 픽셀, `WebView` 타일 로딩, 다크/라이트 테마 전환을
  눈으로 확인하지 못했습니다. 위 3번은 앱과 같은 HTML/JS를 별도 엔진에서 돌린 결과입니다.
- **실차 GPS 경로**: 실제 주행에서 5초·30m 간격 위치가 쌓이는지, 지하주차장·터널에서 점이 끊기는 모습은 미확인.
  데모 모드는 가상 경로라 실제 GPS 품질을 대변하지 않습니다.
- **배터리**: 연결 중 GPS 5초 주기로 인한 실제 소모는 측정하지 못했습니다(연결 해제 시 즉시 해제는 코드 경로 확인).
- **1.2.0 기록 이전**: `SharedPreferences` → SQLite 1회 이전은 코드 경로만 확인했습니다(실기기 데이터 없음).
- **서버 연동**: `tools_car_sync`/`car-api.php` 스펙은 그대로 두었고 실서버 호출도 하지 않았습니다.
  경로(`trip_points`)는 아직 서버로 올리지 않습니다(`route_synced = 0`, `TripExport`로 내보낼 수만 있음).
