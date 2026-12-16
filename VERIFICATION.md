# 검증 기록 — Car Scanner 1.2.0 (feat/cluster-ui)

빌드 환경: Linux 컨테이너, JDK 17.0.21.1+2, Android SDK Platform 35, build-tools 35.0.0,
Kotlin 컴파일러 2.0.21 (`work/airpods-battery/.tools` 공유). **실기기·에뮬레이터·차량 ECU 없음**
(이 SDK에는 emulator·platform-tools가 없습니다).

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
Created /workspace/work/car-scanner/dist/app-debug.apk (969108 bytes)
```

서명은 기존 `keystore/debug.keystore`(`CN=Android Debug`)를 그대로 써서 1.0.0~1.1.3 위에 덮어 설치할 수 있습니다.

## 2. 단위 테스트 (JUnit 4.13.2)

```
JUnit version 4.13.2
OK (181 tests)
```

기존 150건은 그대로 통과하고, 1.2.0에서 **31건을 새로 추가**했습니다.

| 테스트 클래스 | 건수 | 검증 내용 |
| --- | --- | --- |
| `ProtocolTest` | 18 | (1.1.3 그대로) hex·에코·SEARCHING·NUL 정리, ISO-TP 멀티프레임, DTC 페이로드 |
| `PidAndDtcTest` | 25 | (그대로) PID 디코딩, 지원 비트맵, DTC 문자 변환, 사전 |
| `AnalyticsTest` | 16 | (그대로) MAF/Speed-Density 연비, 트립 누적, 가속 타이머, 준비 상태 |
| `DemoSessionTest` | 13 | (그대로) 데모 ELM327 응답, PID·DTC·VIN·프리즈 통합 |
| `CarSyncTest` | 13 | (그대로) JSON 인코더·파서, 주행 스냅샷, 대기열, 차계부 응답 |
| `DrivingLoopTest` | 9 | (그대로) 46초 주행 루프 |
| `ClusterOdometerTest` | 25 | (그대로) 7C6 Flow Control·7E0 폴백·헤더 복구 |
| `KeepAliveTest` | 21 | (그대로) 백그라운드 폴링 모드·핵심 PID·침묵 정리 |
| `TripSyncTest` | 10 | (그대로) 주행 종료 업로드·총 주행거리 판단 |
| **`PlaceNameTest`** (신규) | 8 | 주소 조각 → `송파구 가락동` 같은 짧은 지명, 주소 한 줄에서도 같은 결과, 동/구/도로명만 있을 때, 숫자·국가명 제외, 좌표 요약(소수 3자리) |
| **`LocationPolicyTest`** (신규) | 7 | 하버사인 거리(위도 0.01°≈1.1km), 첫 좌표는 항상 조회, 제자리에서는 재조회 안 함, 250m 이동 시 재조회, 45초 경과 시 재조회, 수집 주기 10초·50m |
| **`TripHistoryTest`** (신규) | 10 | 로컬 주행 기록 JSON 왕복, 최신 우선 정렬, 같은 시작 시각 1건, 60건 제한, `출발지 → 도착지` 제목(한쪽만/동일/없음), 로컬 전용 필드만 사용(`startedAt` 없음) |
| **`ThemeTest`** (신규) | 6 | 기본 다크, dark↔light 전환, 다크/라이트 명암, 강조색 변화, 예전 이름(SURFACE·STROKE·ORANGE) 호환 |

실행 로그: `build/apk/unit-tests.txt`

**Robolectric 뷰 인플레이션 테스트는 넣지 못했습니다.** 이 저장소의 기준 빌더는 AAR을 링크하지 않고
`android.jar` 스텁으로 컴파일한 뒤 일반 `JUnitCore`로 실행하므로, 실제 View를 만들면 `Stub!` 예외가 납니다.
`Robolectric`·`androidx.test`·`android-all`은 AAR/대용량 jar라 `scripts/build-apk.py`의 전제(순수 SDK, libs/ jar만 링크)와
맞지 않습니다. 대신 화면이 쓰는 순수 로직(지명·위치 정책·주행 기록·테마 토큰)을 단위 테스트로 덮었습니다.

## 3. 매니페스트 / APK 검증 (`aapt dump badging`, `apksigner`)

```
package: name='com.leejimin.carscanner' versionCode='6' versionName='1.2.0'
sdkVersion:'26'  targetSdkVersion:'35'
uses-permission: name='android.permission.BLUETOOTH' maxSdkVersion='30'
uses-permission: name='android.permission.BLUETOOTH_ADMIN' maxSdkVersion='30'
uses-permission: name='android.permission.ACCESS_FINE_LOCATION'
uses-permission: name='android.permission.ACCESS_COARSE_LOCATION'
uses-permission: name='android.permission.BLUETOOTH_SCAN'
uses-permission: name='android.permission.BLUETOOTH_CONNECT'
uses-permission: name='android.permission.INTERNET'
uses-permission: name='android.permission.ACCESS_NETWORK_STATE'
uses-permission: name='android.permission.FOREGROUND_SERVICE'
uses-permission: name='android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE'
uses-permission: name='android.permission.POST_NOTIFICATIONS'
```

- 액티비티는 `MainActivity` 하나이고, `HudActivity`와 1.1.3의 화면별 액티비티 11개는 **매니페스트와 코드에서 모두 제거**했습니다
  (`classes.dex`에 `HudActivity` 문자열 없음).
- `ACCESS_FINE_LOCATION`의 `maxSdkVersion="30"` 제한을 없애고 `ACCESS_COARSE_LOCATION`을 추가했습니다(출발·도착 지점).
  `BLUETOOTH_SCAN`의 `neverForLocation`은 그대로 둡니다(위치는 블루투스가 아니라 GPS로만 받음).
- `apksigner verify --verbose`: v2·v3 서명 유효, 서명자 1명. `zipalign -c 4`: 정렬 정상.

### 산출물

| 항목 | 값 |
| --- | --- |
| APK | `/workspace/downloads/car-scanner-1.2.0-preview.apk` (969,108 bytes) |
| SHA-256 | `3b8d36243e38172243b3cecd25b62a8f239bc9ad64e098b0edaee525944dbf65` |
| 소스 | `feat/cluster-ui` @ `758f108` (main `5e6cafa` 위) |
| versionCode / versionName | 6 / 1.2.0 |
| 서명 | debug keystore (CN=Android Debug) — 1.1.3 위에 덮어 설치 가능 |

## 4. 1.1.3 기능 유지 확인 (코드 경로)

- 7C6 Flow Control + 7E0 폴백: `ClusterOdometer` 손대지 않음, 진단·설정의 `계기판 총주행거리 진단 로그`에서 `lastResult`/`lastRawReply` 확인.
- 어댑터 탈거 시 `fail()` → `saveLocalTrip()` → `queueFinishedTrip()` → 업로드 3초 대기 → 서비스 정리 순서 유지(로컬 기록만 먼저 추가).
- 백그라운드 유지 `VehicleKeepAliveService`·`KeepAlive` 그대로, 토글은 어댑터·연동에 있음.
- 앱을 열 때 밀린 업로드 재시도(`flushPendingUploads`)를 `MainActivity.onResume`에 다시 연결.
- CSV 녹화·가속 테스트·DTC/프리즈프레임/모니터·RAW 콘솔·ATZ 생략·명령 간격·배기량·차량 이름·가계부 연결/차량/토큰/자동 업로드 모두 새 탭에 이식.

## 5. 검증하지 못한 것

- **실기기 렌더링**: 에뮬레이터가 없어 4탭 화면, 아크 게이지, 1px 리스트, 테마 전환의 실제 픽셀을 확인하지 못했습니다.
  뷰 생성 순서·`lateinit` 접근·`LayoutParams`는 코드 검토로만 확인했습니다.
- **실차 GPS**: 실제 주행에서 출발·도착 지명이 잡히는지, 지하주차장에서 첫 유효 좌표가 출발 지점이 되는지 미확인.
- **지오코딩 품질**: 기기·통신 상태에 따라 `Geocoder`가 빈 목록을 주면 좌표 요약이 남습니다.
- **서버 연동**: `tools_car_dashboard`/`tools_car_sync` 실서버 호출은 이 환경에서 하지 않았습니다(스펙 변경 없음).
