# 검증 기록 — Car Scanner 1.1.2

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
Created /workspace/work/car-scanner/dist/app-debug.apk (948628 bytes)
```

저장소에 Gradle wrapper(`gradlew`)가 없고 이 컨테이너에는 Gradle 배포본이 없어
`./gradlew testDebugUnitTest assembleDebug`는 실행할 수 없습니다. 대신 저장소의 기준 빌더인
`scripts/build-apk.py`가 **같은 소스**(`app/src/main`, `app/src/test`)를 Kotlin 2.0.21로 컴파일하고
같은 JUnit 4.13.2 테스트를 실행한 뒤 DEX·정렬·서명까지 수행합니다(결과 APK는 Gradle debug APK와 동일 구성).

서명은 기존 `keystore/debug.keystore`(`CN=Android Debug`)를 그대로 사용했습니다 — 1.0.0~1.1.1을 덮어
설치할 수 있습니다.

## 2. 단위 테스트 (JUnit 4.13.2)

```
JUnit version 4.13.2
.................................................................................................................................
Time: 6.484

OK (131 tests)
```

| 테스트 클래스 | 검증 내용 |
| --- | --- |
| `ProtocolTest` (18) | hex 파싱/포맷, 에코·`SEARCHING...`·NUL·`?`·`BUS INIT` 정리, ATRV 전압 파싱, 단일/다중 ECU 프레임, `0:`/`014` 프리픽스, ISO-TP 멀티프레임(VIN), DTC 페이로드, 프리즈 프레임 프레임 번호 |
| `PidAndDtcTest` (25) | RPM·속도·냉각수·부하·MAF·MAP·흡기온·스로틀·점화시기·연료트림·전압·연료량·연료소모율·가동시간·주행거리·오도미터 디코딩, 지원 비트맵 인코딩/디코딩 왕복, DTC 문자(P/C/B/U) 변환, 0 종료 처리, 사전 100개 이상 확인 |
| `AnalyticsTest` (16) | MAF 연비, Speed-Density 공기량(998cc, 3000 RPM에서 22~29 g/s), 연비 km/L·L/100km, 출력 추정, 트립 누적(60 km/h 1시간 → 60 km, 5 L, 12 km/L), 가속 타이머 0-60/0-100/200m/400m, 준비 상태(MIL·PASS/INC/N/A) |
| `DemoSessionTest` (13) | 데모 ELM327 AT 응답, 광고 PID와 실제 응답 일치, 모든 광고 PID 디코딩, 프리즈 프레임 스냅샷, 멀티프레임 VIN, Mode 04 후 코드/MIL 소거, 세션 초기화·PID·DTC·VIN·프리즈 통합, 에코/NUL/`?`를 뿜는 클론에서도 초기화 성공, `SEARCHING...` 뒤 늦게 오는 응답과 180 ms 간격 ISO-TP 프레임 대기 |
| `CarSyncTest` (13) | JSON 인코더·파서 왕복/이스케이프/뒤따르는 문자 거부, 주행 스냅샷, 서버 전송 본문, 배터리·냉각수·MIL·DTC 누적, 로컬 대기열 중복 방지·한도·깨진 저장값, 차계부 응답 해석, 서버 주소 정규화 |
| `DrivingLoopTest` (9) | 46초 주행 루프의 공회전/가속/정속/제동 속도 구간, 냉각수 워밍업, MAF·연비 현실성, UI가 쓰는 필수 PID 존재, 헤더 바이트(0x43)가 데이터에 섞인 DTC 응답 |
| `ClusterOdometerTest` (16) | `62 B0 02` 싱글/멀티프레임·`ATH1` 헤더·`0:`/`1:` 줄 번호 파싱, `NO DATA`·`?`·범위 밖 값 거부, 인접 오프셋 대체, `ATSH 7C6` → `22 B0 02` → `ATSH 7DF` 순서, 클론이 `ATSH`를 거절할 때의 동작, 데모 차량 92,810 km 조회 |
| `KeepAliveTest` (21, **1.1.2 신규**) | 폴링 모드 판단(화면 있음/녹화 중 → 전체, 화면 없음 + 연결 유지 → 백그라운드, 둘 다 없음 → 대기), 백그라운드 주기가 포그라운드보다 느림, 핵심 PID(`0x0C`·`0x0D`·`0x05`)와 연비 입력(`0x0B`·`0x10`·`0x0F`) 필터링, 알림 문구가 **RPM·전압만**(`1,850 RPM · 14.1V`, 값 없음 → `-- RPM · --V`, 냉각수·km/h·°C 없음), 알림 제목, 갱신 스로틀(1초 1회·reset·사용자 간격), 2분 침묵 시 연결 정리(`isStale`), **데모 ELM327로 백그라운드 읽기 순서를 실제 실행해** 코어 PID·전압이 모두 응답하고 그 값으로 알림 한 줄이 만들어지는지 |

실행 로그: `build/apk/unit-tests.txt`

## 3. 매니페스트 / 서비스 검증 (`aapt dump`)

```
package: name='com.leejimin.carscanner' versionCode='4' versionName='1.1.2'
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
$ apksigner verify --verbose downloads/car-scanner-1.1.2.apk
Verifies
Verified using v1 scheme (JAR signing): false
Verified using v2 scheme (APK Signature Scheme v2): true
Verified using v3 scheme (APK Signature Scheme v3): true
Number of signers: 1
```

- 파일: `work/car-scanner/dist/app-debug.apk` → `downloads/car-scanner-1.1.2.apk`
- 크기: 948,628 바이트
- SHA-256: `1d93c42c9de6d8c3ba902cc94509100da3c547223588c7eebec54e92a3693207`
- 안에 들어 있는 것 확인: `res/drawable/ic_stat_vehicle.xml`(알림 아이콘), `classes.dex`에
  `VehicleKeepAliveService`·`vehicle-keep-alive`·`%,d RPM` 문자열

## 5. 백그라운드 연결 유지 (1.1.2)

- **서비스**: `Vehicle`가 연결을 시작할 때(`CONNECTING`) `Prefs.keepAlive`가 켜져 있으면
  `startForegroundService`로 `VehicleKeepAliveService`를 띄우고, 서비스가 `startForeground(id, noti,
  FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)`를 부릅니다. `onCreate`에서 `Vehicle.setKeepAlive(true)`,
  `onDestroy`에서 `false`로 되돌립니다.
- **종료**: `Vehicle.stopInternal()`(홈 [해제]·재연결·앱 종료 경로)과 `fail()`(통신 오류)에서 `stopService`를
  부르고, 서비스도 `onStatus`에서 `IDLE`/`ERROR`를 보면 `stopSelf()`. 시스템이 프로세스를 되살린 경우
  (`intent == null` + 살아 있는 연결 없음)에는 바로 내려갑니다.
- **알림**: 채널 `vehicle-keep-alive`(IMPORTANCE_LOW, 소리·진동·배지 없음). 제목
  `Car Scanner · 연결 유지`, 본문 `1,850 RPM · 14.1V`(값이 없으면 `--`), 하위 텍스트에 어댑터 이름.
  탭 → `MainActivity`(singleTop), 액션 **[연결 끊기]** → `ACTION_DISCONNECT`로 `Vehicle.disconnect()`.
  `setOnlyAlertOnce(true)`, `setOngoing(true)`, API 31+에서는 `FOREGROUND_SERVICE_IMMEDIATE`.
  갱신은 `KeepAlive.Throttle`로 **최대 1초에 한 번**(샘플은 0.9초 주기).
- **백그라운드 폴링**: `KeepAlive.mode(화면 있음, 녹화 중, keepAlive)`가 `VISIBLE`이면 기존과 동일
  (RPM·속도 + 회전 4종), `KEEP_ALIVE`면 `KeepAlive.backgroundPids()`(RPM·속도·냉각수 + MAP/MAF/흡기온 중
  차량이 지원하는 것)만 읽고 **0.9초 주기**로 돕니다. 전압은 5초마다, 총 주행거리는 기존 60초(실패 시 최대
  5분) 간격. `trip.onSample`·`health.onSample`도 그대로 불려 주행 거리·실연비·냉각수 최고·배터리 전압이
  이어서 쌓입니다. `IDLE`(연결 유지 꺼짐 + 화면 없음)일 때만 예전처럼 400 ms 대기로 어댑터를 재웁니다.
- **권한**: Android 13+에서 `POST_NOTIFICATIONS`를 홈 [연결]·[데모 모드]와 연결 설정 [저장 후 연결]에서
  한 번 요청합니다. 거부해도 연결·서비스는 그대로 동작하고(알림만 안 보임) 그 사실을 토스트로 알립니다.
- **침묵 감지**: 백그라운드 유지 중 2분 동안 어떤 센서도 답하지 않으면(`KeepAlive.isStale`) 연결이 죽은
  것으로 보고 그때까지의 주행을 저장한 뒤 서비스를 정리합니다(알림만 남는 일 방지).
- **설정**: 연결 설정 → 고급 설정 → **백그라운드 연결 유지 (상단 알림)** 스위치(기본 켬). 끄면 즉시
  서비스가 내려가고 예전 폴링 동작으로 돌아갑니다.

## 6. 미검증 / 제한 (정직한 보고)

1. **알림·서비스 런타임 미검증** — 에뮬레이터/실기기가 없어 포그라운드 서비스가 실제로 뜨는지,
   상태바에 알림이 보이는지, 알림 문구가 실시간으로 바뀌는지, [연결 끊기]가 동작하는지는 직접 실행해
   보지 못했습니다. 컴파일·DEX·서명·매니페스트 등록까지만 확인했습니다.
2. **실차 ECU 연동 미검증** — 실제 차량과 ELM327 하드웨어가 없어 Classic SPP 연결과 백그라운드에서의
   연결 유지(어댑터가 절전에 들지 않는지)는 확인하지 못했습니다. 백그라운드 읽기 순서는 데모 ELM327로만
   실행해 봤습니다.
3. **2016 모닝 계기판 응답 형식 미확인** — `7C6` · `22 B0 02` 규격과 오프셋(6~8)은 공개 사례로 구현했습니다.
4. **BLE/Wi-Fi 어댑터, CSV 내보내기, 가계부 실서버 연동** — 코드 경로만 구현·검토했고 실기기 시험은 못했습니다.
5. **연비/출력** — 정상 연소(λ=1), 체적효율 0.85, BSFC 227 g/hp·h 가정의 계산값입니다.
6. **배터리 소모** — 백그라운드 유지 중 0.9초 주기 폴링이 실제로 얼마나 소모하는지는 측정하지 못했습니다.
   오래 세워 두는 경우가 문제가 되면 주기를 늘리거나 설정 스위치를 끄면 됩니다.
