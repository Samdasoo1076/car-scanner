# 검증 기록 — Car Scanner 1.0.0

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
Created /workspace/work/car-scanner/dist/app-debug.apk (883014 bytes)
```

## 2. 단위 테스트 (JUnit 4.13.2)

```
JUnit version 4.13.2
...............................................................................
Time: 4.04
OK (81 tests)
```

| 테스트 클래스 | 검증 내용 |
| --- | --- |
| `ProtocolTest` (18) | hex 파싱/포맷, 에코·`SEARCHING...`·NUL·`?`·`BUS INIT` 정리, ATRV 전압 파싱, 단일/다중 ECU 프레임, `0:`/`014` 프리픽스, ISO-TP 멀티프레임(VIN), DTC 페이로드, 프리즈 프레임 프레임 번호 |
| `PidAndDtcTest` (25) | RPM·속도·냉각수·부하·MAF·MAP·흡기온·스로틀·점화시기·연료트림·전압·연료량·연료소모율·가동시간·주행거리·오도미터 디코딩, 지원 비트맵 인코딩/디코딩 왕복, DTC 문자(P/C/B/U) 변환, 0 종료 처리, 사전 100개 이상 확인 |
| `AnalyticsTest` (16) | MAF 연비, Speed-Density 공기량(998cc, 3000 RPM에서 22~29 g/s), 연비 km/L·L/100km, 출력 추정, 트립 누적(60 km/h 1시간 → 60 km, 5 L, 12 km/L), 가속 타이머 0-60/0-100/200m/400m, 준비 상태(MIL·PASS/INC/N/A) |
| `DemoSessionTest` (13) | 데모 ELM327 AT 응답, 광고 PID와 실제 응답 일치, 모든 광고 PID 디코딩, 프리즈 프레임 스냅샷, 멀티프레임 VIN, Mode 04 후 코드/MIL 소거, 세션 초기화·PID·DTC·VIN·프리즈 통합, 에코/NUL/`?`를 뿜는 클론에서도 초기화 성공, `SEARCHING...` 뒤 늦게 오는 응답과 180 ms 간격 ISO-TP 프레임 대기 |
| `DrivingLoopTest` (9) | 46초 주행 루프의 공회전/가속/정속/제동 속도 구간, 냉각수 워밍업, MAF·연비 현실성, UI가 쓰는 필수 PID 존재, 헤더 바이트(0x43)가 데이터에 섞인 DTC 응답이 잘리지 않음 |

실행 로그: `build/apk/unit-tests.txt`

## 3. APK 검증

```
$ apksigner verify --verbose --print-certs dist/app-debug.apk
Verifies
Verified using v1 scheme (JAR signing): false
Verified using v2 scheme (APK Signature Scheme v2): true
Verified using v3 scheme (APK Signature Scheme v3): true
Number of signers: 1
Signer #1 certificate DN: CN=Android Debug, O=Android, C=US
Signer #1 certificate SHA-256 digest: da5b289628df34ec66c9cbb3fad5ea6d16c68e0a41f27fde6c28548ff618a145
```

```
$ zipalign -c -v 4 dist/app-debug.apk
... 870739 META-INF/MANIFEST.MF (OK - compressed)
Verification succesful
```

```
package: name='com.leejimin.carscanner' versionCode='1' versionName='1.0.0'
sdkVersion:'26'  targetSdkVersion:'35'
application-label:'Car Scanner'
launchable-activity: name='com.leejimin.carscanner.ui.MainActivity'
uses-permission: BLUETOOTH(max 30), BLUETOOTH_ADMIN(max 30), ACCESS_FINE_LOCATION(max 30),
                 BLUETOOTH_SCAN, BLUETOOTH_CONNECT, INTERNET, ACCESS_NETWORK_STATE
```

- 파일: `work/car-scanner/dist/app-debug.apk` → `downloads/car-scanner-1.0.0.apk`
- 크기: 883,014 바이트
- SHA-256: `9fe203b218a8fb35380a331dad7b4e40db42447902e6af20f140bd2e0b3cdad0`

## 4. 코드 수준 확인

- 외부 AAR/Gradle 의존성 0개: `app/build.gradle.kts`의 유일한 의존성은 JUnit(테스트 전용).
  DEX에는 `kotlin-stdlib`과 앱 클래스만 포함됩니다.
- `compileSdk 35`/`minSdk 26` 심볼 확인: API 29+ `MediaStore.Downloads`, API 33+ BLE API는
  `Build.VERSION.SDK_INT` 분기 안에서만 호출.
- 블루투스 권한: Android 12+ `BLUETOOTH_SCAN`/`CONNECT`, 11 이하 `BLUETOOTH`/`ADMIN`/
  `ACCESS_FINE_LOCATION`을 매니페스트와 런타임 요청 양쪽에 반영.
- 송수신 로그: `RingLog`(400개)에 TX/RX/INFO/ERROR 저장, 터미널 화면에서 실시간 표시·복사.

## 5. 미검증 / 제한 (정직한 보고)

1. **실차 ECU 연동 미검증** — 실제 차량과 ELM327 하드웨어가 없어 Classic SPP 연결, 프로토콜 자동
   탐색, 실제 PID 응답 속도는 확인하지 못했습니다. 프로토콜·파서·세션은 데모 어댑터와
   "에코/NUL/`?`를 뿜는 클론" 시뮬레이터로만 검증했습니다.
2. **UI 런타임 미검증** — 에뮬레이터/실기기가 없어 화면 렌더링과 터치 동작을 직접 실행해 보지
   못했습니다. 컴파일·DEX 변환·서명은 통과했습니다.
3. **BLE/Wi-Fi 어댑터** — 코드 경로만 구현했고 실제 기기로 시험하지 못했습니다.
4. **CSV 내보내기** — Android 10+ MediaStore 경로는 코드 검토만 했고 실기기에서 쓰기/공유를
   확인하지 못했습니다 (Android 8~9는 앱 전용 폴더).
5. **연비/출력** — 정상 연소(λ=1), 기본 체적효율 0.85, BSFC 227 g/hp·h 가정의 계산값입니다.
   실제 ECU 분사량과는 차이가 있을 수 있습니다.
