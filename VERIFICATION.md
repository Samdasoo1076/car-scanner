# 검증 기록 — Car Scanner 1.2.3 (feat/cluster-ui)

빌드 환경: Linux 컨테이너, JDK 17.0.21.1+2, Android SDK Platform 35, build-tools 35.0.0,
Kotlin 컴파일러 2.0.21 (`work/airpods-battery/.tools` 공유). **실기기·에뮬레이터·차량 ECU 없음**
(이 SDK에는 emulator·platform-tools가 없습니다).

1.2.3 = 1.2.2(`fb1a7d8`) 위에 VIN 차종 자동 판별과 제조사별 인식(고장 코드·배기량·총주행거리 프로브)을 더한 판입니다.
① `core/VinDecoder.kt`가 17자리 VIN에서 제조사·차종·연식·배기량 힌트를 판별하고,
② `Vehicle.connect()`가 연결 성공 뒤 1회 `readVin(2500)`으로 판별해 `Status(detectedVehicle·vin·manufacturer·activeDisplacementCc)`를
채우며 `MainActivity` 헤더가 `HeaderTitle.forStatus(detectedVehicle, prefs.vehicleName)`로 그리게 했습니다.
③ `DtcDatabase.describe(code, manufacturer)`가 제조사 고유 코드(P1xxx·C1xxx 등)를 현대/기아/제네시스·KGM(쌍용)·
쉐보레(GM)·르노코리아 별로 해석하고, 매핑 없는 고유 코드는 타 브랜드 설명 없이 안내합니다.
④ `Vehicle.buildSample()`의 Speed-Density 계산은 VIN 판별 배기량을 세션 한정으로 우선 적용하고 설정값 998cc는 덮어쓰지 않습니다.
⑤ `ClusterOdometer.read(session, manufacturer)`는 현대/기아/제네시스·UNKNOWN일 때만 `7C6`·`7E0` 프로브를 보내고,
타 제조사는 표준 `01 A6`만 씁니다. 1.2.2의 데모 고정 수정과 1.2.1의 SQLite·경로 지도는 그대로입니다.

## 1. 빌드

```
python3 scripts/build-apk.py
1/6 Compile Android resources
2/6 Compile application
3/6 Compile and run unit tests
OK (270 tests)
4/6 Convert application to DEX
5/6 Align and sign APK
6/6 Verify APK
Verifies
Verified using v2 scheme (APK Signature Scheme v2): true
Verified using v3 scheme (APK Signature Scheme v3): true
Number of signers: 1
Created /workspace/work/car-scanner/dist/app-debug.apk (1005972 bytes)
```

서명은 기존 `keystore/debug.keystore`(`CN=Android Debug`)를 그대로 써서 1.0.0~1.2.2 위에 덮어 설치할 수 있습니다.

## 2. 단위 테스트 (JUnit 4.13.2)

```
JUnit version 4.13.2
OK (270 tests)
```

1.2.3에서 **42건을 새로 추가**했습니다(1.2.2의 228건 + 42건 = 270건).

| 테스트 클래스 | 건수 | 검증 내용 |
| --- | --- | --- |
| **`VinDecoderTest`** | 24 | 티볼리(KPBXH/KPT26)·모닝(KNAB)·레이(KNAC)·K3(KNAF)·K5·스포티지·쏘렌토·아반떼·쏘나타·그랜저·캐스퍼·투싼·싼타페·트랙스·크루즈·말리부·스파크·SM6·QM6·제네시스 WMI/VDS/배기량 힌트, 수입차 WMI(BMW/벤츠/테슬라/토요타/혼다/닛산/폭스바겐/아우디/볼보/포드/GM), 연식 표(2001~2030), 매핑 없는 모델의 제조사+연식 폴백(모닝·티볼리 오표시 방지), 형식 오류 `null`(16/18자리·I/O/Q·공백), 소문자 정규화 |
| **`DtcDatabaseTest`** | 11 | 공통 코드의 제조사 무관 해석, 제조사 고유 코드 판별, 현대/기아 같은 P1102의 다른 뜻, 기아에 없는 P1103에 현대 설명이 새지 않음, 제네시스=현대 계열, KGM(쌍용)·쉐보레(GM)·르노코리아 코드, 미매핑 고유 코드의 브랜드별 안전 안내, `known(code, manufacturer)` |
| **`HeaderTitleTest`** | 4 | 헤더 차량 이름 우선순위(연결 중 `detectedVehicle` > 설정 이름, VIN 없음/IDLE 폴백, 공백 다듬기, 둘 다 빈 값 방어) |
| **`ClusterOdometerTest`**(추가 3건) | 28 | 타 제조사(KGM/쉐보레/르노/토요타/BMW)에서 `7C6`·`7E0` 명령을 전혀 보내지 않고 `타 제조사(…) — 표준 OBD 01 A6만 조회`를 남김, 현대/기아/제네시스/UNKNOWN만 프로브 허용, 해당 제조사에서는 기존 7C6 조회·7DF 복구 그대로 |

1.2.2 이하의 228건(`TransportChoiceTest` 10건 포함)은 그대로입니다.

| 테스트 클래스 | 건수 | 검증 내용 |
| --- | --- | --- |
| **`TransportChoiceTest`** | 10 | `persisted()`가 CLASSIC/BLE/WIFI만 저장하고 DEMO는 null(덮어쓰지 않음), BLE→데모 선택 뒤에도 저장 값 BLE 유지, `stored()`가 예전 `DEMO`·빈 값·알 수 없는 값을 CLASSIC으로 읽음, `headerConnect()`가 DEMO 저장 시 CLASSIC 복구(`recoveredFromDemo`)·기기 없으면 설정 안내(`needsDevice`)·WIFI는 주소 없이도 연결·실제 방식은 복구 없이 그대로 시도 |

1.2.1의 218건(1.2.0 대비 37건 추가: `TripDatabaseTest`·`TripRouteTest`·`TripMapTest`·`TripExportTest` 등)은 그대로입니다.

| 테스트 클래스 | 건수 | 검증 내용 |
| --- | --- | --- |
| `ProtocolTest`·`PidAndDtcTest`·`AnalyticsTest`·`DemoSessionTest`·`CarSyncTest`·`DrivingLoopTest`·`ClusterOdometerTest`·`KeepAliveTest`·`TripSyncTest`·`ThemeTest` | 150 | (1.2.0 그대로) 프로토콜·PID·DTC·연비·데모·동기화·계기판 주행거리·연결 유지·테마 |
| `PlaceNameTest` | 8 | 지명 만들기 + 위치 정책. 수집 주기를 10초·50m → **5초·30m**(경로 기록용)로 바꾼 것 반영 |
| `LocationPolicyTest` | 7 | 하버사인 거리, 첫 좌표 조회, 250m/45초 재조회 규칙 (그대로) |
| `TripHistoryTest` | 10 | 1.2.0 SharedPreferences JSON 읽기(1회 이전용) 왕복·정렬, `출발지 → 도착지` 제목, 저장 필드(`demo`·`maxSpeedKmh`·`clientId`·`routeSynced`), 주행 시간. 60건 제한 검사는 제거 |
| **`TripDatabaseTest`** | 8 | `car-scanner.db` 이름·버전, `trips` 필수 13개 컬럼(`client_id`·`route_synced` 포함), `started_at_ms` UNIQUE, `trip_points` 7개 컬럼, `idx_trip_points_trip`·`idx_trips_client`, 자동 삭제(LIMIT/DELETE) 없음, 1회 이전 플래그 |
| **`TripRouteTest`** | 11 | 첫 점 항상 기록, 정차 중(15m 미만) 중복 방지, 30m 이상 즉시 기록, 30m 미만은 5초 후, 순번(seq), 도착 점 덧붙임, 음수·NaN 속도 0 처리, 갱신 주기 5초·30m, 데모 경로(가락동→잠실 2.4km) 보간·랩, 데모 주행이 속도대로 점을 만드는지 |
| **`TripMapTest`** | 13 | 속도 5단계 색 경계(0/20/40/60/80), 음수·NaN, 범례 순서, 선분 속도=두 점 평균·색, 지도 범위·최소 폭, 5,000점→1,000점 솎아 내기(첫·마지막 보존), `오늘 08:42 ~ 09:06 (24분)`·자정 넘김·월일 표기, 걸린 시간 문구 |
| **`TripExportTest`** | 5 | `client_id` 고정 UUID(같은 시작 시각=같은 값, 36자), JSON 한 건에 머리+`points` 배열, JSON 왕복, 지정 id·`route_synced` 반영, 저장 형식 필드 |

실행 로그: `build/apk/unit-tests.txt`

**SQLite 파일 자체는 JVM에서 열지 못합니다.** 기준 빌더는 `android.jar` 스텁으로 컴파일한 뒤 일반 `JUnitCore`로
돌리므로 `SQLiteOpenHelper`/`ContentValues`가 `Stub!`입니다. 그래서 DB는 ① 스키마 SQL 계약, ② 저장 전에
계산되는 값(경로 점 필터·속도 색·구간·시각 문구·UUID·JSON)을 나눠 검증했습니다.

## 3. 경로 지도 렌더 확인 (실기기 대신 스크립트로)

`scripts/check-map-html.py`가 `TripMapDialog.kt`의 **실제 HTML 템플릿·스크립트를 그대로 뽑아**, Kotlin과 같은
치환 규칙으로 샘플 경로(79점, 0~110 km/h)를 채운 뒤 QuickJS + 기록형 가짜 Canvas에서 실행합니다.

```
ONLINE  {"zoom":14,"w":390,"h":600,"minX":92,"maxX":298,"minY":151,"maxY":449,
         "lineTo":156,"strokes":74,"arcs":4,"images":6,"texts":3,
         "colors":["#FBBF24","#34D399","#38BDF8","#FB923C","#F87171", ...],
         "labels":["출발","도착","© OpenStreetMap · © CARTO"],"offline":false,"loaded":6,"failed":0}
OFFLINE {..., "images":0, "failed":6, "offline":true, "labels":[...,"오프라인 · 격자 지도"]}
problems: none
```

확인한 것:

- 자리표시자(`$PATH` 등)가 하나도 남지 않고 스크립트가 예외 없이 실행된다.
- `fit()`이 줌 14를 고르고, 경로 전체가 화면(390×600) 안에 들어온다(92~298 × 151~449).
- 선분 73개(79점)에 다섯 단계 색이 모두 쓰이고, 출발·도착 핀 4개(그림자+본체)와 라벨이 그려진다.
- 타일이 로드되면 이미지 6장을 깔고, 모두 실패하면 `offline`이 켜져 격자 위에 경로만 그리고
  `오프라인 · 격자 지도`를 표시한다(이때도 선분은 그대로).
- 샘플 HTML은 `build/map-sample.html`(저장소 미포함)에 남습니다.

실제 `WebView`의 픽셀·타일 로딩·핀치/스크롤 감각은 실기기에서 확인해야 합니다(아래 5번).

## 4. 매니페스트 / APK 검증 (`aapt dump badging`, `apksigner`)

```
package: name='com.leejimin.carscanner' versionCode='8' versionName='1.2.2'
sdkVersion:'26'  targetSdkVersion:'35'
uses-permission: BLUETOOTH(maxSdk 30) · BLUETOOTH_ADMIN(maxSdk 30) · ACCESS_FINE_LOCATION ·
                 ACCESS_COARSE_LOCATION · BLUETOOTH_SCAN(neverForLocation) · BLUETOOTH_CONNECT ·
                 INTERNET · ACCESS_NETWORK_STATE · FOREGROUND_SERVICE ·
                 FOREGROUND_SERVICE_CONNECTED_DEVICE · POST_NOTIFICATIONS
application-debuggable
```

- 권한은 1.2.0과 동일합니다(새 권한 없음). 경로 지도 타일은 기존 `INTERNET`을 씁니다.
- `apksigner verify --verbose`: v2·v3 서명 유효, 서명자 1명. `zipalign -c 4`: 정렬 정상.
- DEX 확인: `TripDatabase`·`TripSchema`·`TripStore`·`TripPoint`·`TripExport`·`TripIds`·`TripRoute`·
  `TripPathRecorder`·`TripSpeeds`·`TripPath`·`TripFormat`·`TripMapDialog`와 1.2.2의 `TransportChoice`(메서드
  `persisted`·`stored`·`headerConnect`, `HeaderPlan.recoveredFromDemo`·`needsDevice`)가 들어 있고,
  옛 `TripHistoryStore` 문자열은 **0건**(완전히 교체됨).

### 산출물

| 항목 | 값 |
| --- | --- |
| APK | `/workspace/downloads/car-scanner-1.2.2-preview.apk` (993,684 bytes) |
| SHA-256 | `d850ed56e3e41bd14578ab7ec6a4b840966fdb37d09b64e4fb5a44d991ec6b57` |
| 소스 | `feat/cluster-ui` HEAD (1.2.2, 1.2.1 `de26754` 위) |
| versionCode / versionName | 8 / 1.2.2 |
| 서명 | debug keystore (CN=Android Debug) — 1.2.1 위에 덮어 설치 가능 |

## 5. 검증하지 못한 것

- **1.2.2 버그 수정의 실기기 확인**: 에뮬레이터·실기기·ELM327이 없어 `DiagPage`에서 데모를 고른 뒤 헤더 [연결]을
  누르는 터치 흐름 자체는 확인하지 못했습니다. 규칙(`TransportChoice`)은 단위 테스트 10건으로 검증했고,
  `MainActivity.connectNow()`·`connectCurrent()`·`DiagPage` 호출부는 코드 검토로만 확인했습니다.
- **실기기 렌더링**: 에뮬레이터가 없어 지도 화면의 실제 픽셀, `WebView` 타일 로딩, 다크/라이트 테마 전환을
  눈으로 확인하지 못했습니다. 위 3번은 앱과 같은 HTML/JS를 별도 엔진에서 돌린 결과입니다.
- **실차 GPS 경로**: 실제 주행에서 5초·30m 간격 위치가 쌓이는지, 지하주차장·터널에서 점이 끊기는 모습은 미확인.
  데모 모드는 가상 경로라 실제 GPS 품질을 대변하지 않습니다.
- **배터리**: 연결 중 GPS 5초 주기로 인한 실제 소모는 측정하지 못했습니다(연결 해제 시 즉시 해제는 코드 경로 확인).
- **1.2.0 기록 이전**: `SharedPreferences` → SQLite 1회 이전은 코드 경로만 확인했습니다(실기기 데이터 없음).
- **서버 연동**: `tools_car_sync`/`car-api.php` 스펙은 그대로 두었고 실서버 호출도 하지 않았습니다.
  경로(`trip_points`)는 아직 서버로 올리지 않습니다(`route_synced = 0`, `TripExport`로 내보낼 수만 있음).
