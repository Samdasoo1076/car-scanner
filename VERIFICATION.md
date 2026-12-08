# 검증 기록 — Car Scanner 1.1.1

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
Created /workspace/work/car-scanner/dist/app-debug.apk (940358 bytes)
```

저장소에 Gradle wrapper(`gradlew`)가 없고 이 컨테이너에는 Gradle 배포본이 없어
`./gradlew testDebugUnitTest assembleDebug`는 실행할 수 없습니다. 대신 저장소의 기준 빌더인
`scripts/build-apk.py`가 **같은 소스**(`app/src/main`, `app/src/test`)를 Kotlin 2.0.21로 컴파일하고
같은 JUnit 4.13.2 테스트를 실행한 뒤 DEX·정렬·서명까지 수행합니다(결과 APK는 Gradle debug APK와 동일 구성).

## 2. 단위 테스트 (JUnit 4.13.2)

```
JUnit version 4.13.2
..............................................................................................................
Time: 5.496

OK (110 tests)
```

| 테스트 클래스 | 검증 내용 |
| --- | --- |
| `ProtocolTest` (18) | hex 파싱/포맷, 에코·`SEARCHING...`·NUL·`?`·`BUS INIT` 정리, ATRV 전압 파싱, 단일/다중 ECU 프레임, `0:`/`014` 프리픽스, ISO-TP 멀티프레임(VIN), DTC 페이로드, 프리즈 프레임 프레임 번호 |
| `PidAndDtcTest` (25) | RPM·속도·냉각수·부하·MAF·MAP·흡기온·스로틀·점화시기·연료트림·전압·연료량·연료소모율·가동시간·주행거리·오도미터 디코딩, 지원 비트맵 인코딩/디코딩 왕복, DTC 문자(P/C/B/U) 변환, 0 종료 처리, 사전 100개 이상 확인 |
| `AnalyticsTest` (16) | MAF 연비, Speed-Density 공기량(998cc, 3000 RPM에서 22~29 g/s), 연비 km/L·L/100km, 출력 추정, 트립 누적(60 km/h 1시간 → 60 km, 5 L, 12 km/L), 가속 타이머 0-60/0-100/200m/400m, 준비 상태(MIL·PASS/INC/N/A) |
| `DemoSessionTest` (13) | 데모 ELM327 AT 응답, 광고 PID와 실제 응답 일치, 모든 광고 PID 디코딩, 프리즈 프레임 스냅샷, 멀티프레임 VIN, Mode 04 후 코드/MIL 소거, 세션 초기화·PID·DTC·VIN·프리즈 통합, 에코/NUL/`?`를 뿜는 클론에서도 초기화 성공, `SEARCHING...` 뒤 늦게 오는 응답과 180 ms 간격 ISO-TP 프레임 대기 |
| `CarSyncTest` (13) | JSON 인코더·파서 왕복/이스케이프/뒤따르는 문자 거부, 주행 스냅샷(평균 속도·평균 연비·누적 주행거리·1줄 요약·짧은 주행), 서버 전송 본문과 되읽기, 배터리 최저/충전 전압·냉각수·MIL·DTC 누적과 초기화, 로컬 대기열 중복 방지·한도·재시도 포기·깨진 저장값, 차계부 응답 해석(금액 문자열·소모품 상태), 서버 주소 정규화 |
| `DrivingLoopTest` (9) | 46초 주행 루프의 공회전/가속/정속/제동 속도 구간, 냉각수 워밍업, MAF·연비 현실성, UI가 쓰는 필수 PID 존재, 헤더 바이트(0x43)가 데이터에 섞인 DTC 응답이 잘리지 않음 |
| `ClusterOdometerTest` (16, 1.1.1 신규) | `62 B0 02` 싱글프레임·ISO-TP 멀티프레임·`ATH1` 헤더 붙은 응답·`0:`/`1:` 줄 번호 파싱(Kona 92,810 km / Picanto 9,833 km), `NO DATA`·`?`·`BUFFER FULL`·빈 응답·범위 밖(FF FF FF, 0 km) 거부, 기본 오프셋 실패 시 인접 오프셋(4~8) 대체, `ATSH 7C6` → `22 B0 02` → `ATSH 7DF` 전송 순서, `NO DATA`/타임아웃 뒤에도 헤더 복구, 클론이 `ATSH`를 거절하면 조회·복구를 보내지 않음, 연결 끊김에서 예외 없이 null, 데모 차량은 7C6에서만 응답하고 실제 조회 경로로 92,810 km, 실패 시 원본 응답이 세션 로그에 남음 |

실행 로그: `build/apk/unit-tests.txt`

## 3. APK 검증

```
$ apksigner verify --verbose --print-certs dist/app-debug.apk
Verifies
Verified using v2 scheme (APK Signature Scheme v2): true
Verified using v3 scheme (APK Signature Scheme v3): true
Number of signers: 1
Signer #1 certificate DN: CN=Android Debug, O=Android, C=US
```

```
package: name='com.leejimin.carscanner' versionCode='3' versionName='1.1.1'
sdkVersion:'26'  targetSdkVersion:'35'
application-label:'Car Scanner'
launchable-activity: name='com.leejimin.carscanner.ui.MainActivity'
```

- 파일: `work/car-scanner/dist/app-debug.apk` → `downloads/car-scanner-1.1.1.apk`
- 크기: 940,358 바이트
- SHA-256: `c50291bffe12cd22f74411cf10dd58e2becc7e470b707a8c3949465e3f729c62`

## 4. 계기판 총주행거리 (1.1.1)

- `ClusterOdometer`가 `ATSH 7C6` → `22 B0 02` → `ATSH 7DF`를 `Elm327Session.exclusive`(명령 잠금) 안에서
  한 묶음으로 보냅니다. 폴링 스레드가 명령 사이에 끼어들어 7C6 헤더로 `01 xx` 센서를 읽는 일이 없습니다.
- 헤더 복구는 `finally`에서 실행되며, `ATSH 7DF`가 두 번 거절되면 `ATD` + `ATE0/ATL0/ATS0/ATH0` 재적용까지 합니다.
- `Vehicle`은 연결 직후 1회, 이후 60초마다 표준 `A6` → 계기판 순서로 시도하고, 읽은 값을 PID `0xA6`로
  대시보드·모든 센서·차계부 누적 주행거리에 반영합니다. 조회가 실패해도 폴링은 계속 돕니다.
- RAW 터미널에 `계기판 총주행거리 읽기 (7C6 · 22 B0 02)` 버튼을 추가해 즉시 재시도·로그 확인이 가능합니다.
- 마지막 조회 결과와 원본 응답(`lastResult`/`lastRawReply`)은 **연결 설정 → 진단 정보**에 남습니다. 세션 로그는 폴링 때문에 몇 초 만에 밀리지만 이 값은 유지됩니다.

## 5. 가계부 연동 (1.1.0)

- 서버 API는 `money-app` 저장소의 `server/mobile/car-api.php`·`car-logic.php`이며, `php -l` 15개 파일 통과,
  순수 계산 단위시험 `php tests/test-car-logic.php` 52건 통과를 따로 기록했습니다.
- 이 앱에서는 JSON·모델·대기열·스냅샷을 JVM 단위시험(`CarSyncTest`)으로 확인했습니다.
- 실제 `money.leejimin.kr`에 대한 연결 코드 승인·주행 전송은 이 빌드 환경에서 실행하지 못했습니다
  (서버에 차량 API를 배포한 뒤 실기기에서 확인해야 합니다).

## 6. 미검증 / 제한 (정직한 보고)

1. **실차 ECU 연동 미검증** — 실제 차량과 ELM327 하드웨어가 없어 Classic SPP 연결, 프로토콜 자동
   탐색, 실제 PID 응답 속도는 확인하지 못했습니다. 프로토콜·파서·세션은 데모 어댑터와
   "에코/NUL/`?`를 뿜는 클론" 시뮬레이터로만 검증했습니다.
2. **2016 모닝 계기판 응답 형식 미확인** — `7C6` · `22 B0 02` 규격과 오프셋(6~8, 24비트 big-endian)은
   공개 사례(Kona/Niro, Picanto)를 근거로 구현했습니다. 이 차에서 실제로 그 응답이 오는지, 오프셋이 같은지는
   차량에서 직접 확인해야 합니다. 응답이 다르면 RAW 터미널 로그의 원본 바이트로 오프셋을 맞출 수 있습니다.
3. **UI 런타임 미검증** — 에뮬레이터/실기기가 없어 화면 렌더링과 터치 동작을 직접 실행해 보지
   못했습니다. 컴파일·DEX 변환·서명은 통과했습니다.
4. **BLE/Wi-Fi 어댑터** — 코드 경로만 구현했고 실제 기기로 시험하지 못했습니다.
5. **CSV 내보내기** — Android 10+ MediaStore 경로는 코드 검토만 했고 실기기에서 쓰기/공유를
   확인하지 못했습니다 (Android 8~9는 앱 전용 폴더).
6. **가계부 연동** — 서버 배포 전에는 차계부 화면이 "불러오지 못했습니다"로 표시됩니다. 연결 코드 승인,
   주행 전송, 대기열 재전송은 실기기·실서버로 확인하지 못했습니다. 네트워크 오류 시 재시도 규칙만
   단위시험으로 검증했습니다.
7. **연비/출력** — 정상 연소(λ=1), 기본 체적효율 0.85, BSFC 227 g/hp·h 가정의 계산값입니다.
   실제 ECU 분사량과는 차이가 있을 수 있습니다.
