# Car Scanner — OBD-II 진단 앱 (자체 구현)

2016년식 기아 더 뉴 모닝(TA, 1.0 카파 가솔린)과 알리익스프레스 미니 ELM327 V1.5/V2.1
블루투스 스캐너 조합을 기준으로 만든 네이티브 안드로이드 OBD-II 앱입니다.
Car Scanner ELM OBD2의 **공개된 화면 구성과 기능**만 참고했고, 코드는 전부 새로 작성했습니다
(상용 앱의 APK/바이너리는 사용하지 않았습니다).

- 패키지: `com.leejimin.carscanner`
- 버전: `1.0.0` (versionCode 1)
- minSdk 26 / targetSdk 35 / compileSdk 35
- 순수 Android SDK + Kotlin stdlib (AndroidX·AAR·Gradle 의존성 없음)
- APK: [Releases v1.0.0](https://github.com/Samdasoo1076/car-scanner/releases/tag/v1.0.0) 의 `car-scanner-1.0.0.apk`
  (빌드 산출물 `dist/`, 서명 키 `keystore/`, 빌드 도구 `.tools/`는 저장소에 올리지 않습니다)

## 화면

| 화면 | 내용 |
| --- | --- |
| 홈 | 연결 상태 카드(상태·어댑터·프로토콜·배터리·차량), [연결]/[해제]/[데모 모드], 2열 타일 10개 |
| 대시보드 | 아날로그 RPM/속도 게이지(바늘 애니메이션·눈금·6,500 RPM 레드존), 디지털 카드 6개, RPM 스파크라인, 게이지/디지털&바/차트 3모드, 화면 꺼짐 방지 |
| 실시간 데이터 | 센서 18종 목록, 탭하면 라인 차트 팝업, CSV 녹화 시작/중지 |
| 모든 센서 | 차량이 광고한 PID 전체를 순환 조회, VIN 표시, 탭하면 수집한 값의 라인 차트 |
| 고장 코드 | 확정(Mode 03)/대기(07)/영구(0A) 탭, 한국어 설명, 2중 확인 후 Mode 04 삭제 |
| 프리즈 프레임 | Mode 02 스냅샷 + 저장 원인 코드 |
| 배출가스 자가진단 | MIL 점등 여부, 저장 코드 수, 항목별 PASS/INC/N/A |
| 가속 테스트 | 0-60 km/h, 0-100 km/h, 0-200 m, 0-400 m 자동 출발 감지, 최고 기록 저장 |
| 주행 통계 | 주행 시간·거리·평균/최고 속도·최고 RPM·평균 연비·소모 연료, 트립 초기화 |
| HUD | 좌우 반전(앞유리 반사), 대형 속도, RPM 바, 냉각수·전압, MIL 경고 |
| 연결 설정 | Classic/BLE/Wi-Fi/데모 선택, 페어링 기기 목록, ATZ 생략, 명령 간격, 배기량, 차량 이름, 진단 정보 |
| RAW 터미널 | AT 명령 직접 전송, Quick 명령, 세션 로그 전체 보기/복사/지우기 |

## 데모 모드

차와 어댑터가 없어도 홈의 **[데모 모드]** 만 누르면 모든 화면이 실제 데이터로 움직입니다.
`DemoVehicle`이 2016 모닝 1.0의 46초 시내 주행 루프(공회전 → 60 km/h → 100 km/h → 제동)를
시뮬레이션하고, ELM327 응답 형식 그대로 돌려줍니다.

- 확정 코드 2건(P0133, P0171), 대기(P0300), 영구(P0420), 프리즈 프레임, VIN `KNAB2511BGT123456`
- 배출가스 모니터: MIL 점등, 촉매 PASS / 증발가스 INC / O2 히터 INC
- Mode 04를 보내면 코드·프리즈 프레임·MIL이 실제처럼 지워집니다 (재연결하면 복원)

## 실차 연결 순서

1. 폰 설정 → 블루투스에서 `OBD2`(또는 `V-LINK` 등) 페어링. PIN은 보통 `1234` / `0000`.
2. 시동을 켜거나 최소 IGN ON 상태로 둡니다 (ELM327은 ACC에서는 응답하지 않는 경우가 많음).
3. 앱 → **연결 설정** → 연결 방식 `블루투스` → 목록에서 기기 선택 → **저장 후 연결**.
4. 처음 연결 시 `주변 기기` 권한을 허용합니다.
5. 홈 카드에 프로토콜(예: `ISO 15765-4 CAN (11비트, 500k) · 자동`)과 배터리 전압이 뜨면 성공입니다.

저가형 클론이 `ATZ`에서 멈추거나 초기화가 느리면 설정에서 **ATZ 생략**을 켜세요.
명령 간격(기본 30 ms)은 클론이 응답을 놓칠 때 50~100 ms로 올리면 안정적입니다.

## 빌드

```bash
cd work/car-scanner
python3 scripts/build-apk.py          # 리소스 → Kotlin → JUnit → DEX → 정렬 → 서명 → 검증
```

`.tools`는 `work/airpods-battery/.tools`(JDK 17, Android SDK 35, build-tools 35.0.0,
Kotlin 2.0.21 컴파일러)를 심볼릭 링크로 공유합니다. Gradle 빌드도 열려 있지만
(`./gradlew assembleDebug`) 이 환경에서는 `scripts/build-apk.py`가 기준입니다.

## 구조

```
app/src/main/java/com/leejimin/carscanner/
  core/                     # 안드로이드 비의존 프로토콜 계층 (JVM 단위 테스트 대상)
    Hex.kt                  # hex 파싱/포맷
    ElmResponse.kt          # 에코·SEARCHING·NUL·'>'·'?' 정리
    ObdFrame.kt             # 단일/멀티프레임(ISO-TP) 응답 조립
    PidRegistry.kt          # Mode 01 PID 40여 종 + 지원 비트맵
    DtcDatabase.kt          # 한국어 DTC 140여 종 + 코드 디코딩
    MonitorStatus.kt        # PID 01 준비 상태
    FuelMath.kt             # MAF / Speed-Density 연비, 출력 추정
    TripComputer.kt         # 트립 누적
    AccelerationTimer.kt    # 0-60/0-100/200m/400m
    Elm327Session.kt        # AT 초기화, PID/DTC/프리즈/VIN, 링버퍼 로그
    Transport.kt            # Classic SPP(+리플렉션 폴백), BLE UART, Wi-Fi TCP, 데모
    DemoVehicle.kt          # 모닝 1.0 주행 시뮬레이터
    Prefs.kt                # 연결/차량 설정
    Vehicle.kt              # 폴링 스레드, 파생값, 히스토리, CSV 녹화
  ui/                       # 화면 (전부 코드로 그린 뷰 + 커스텀 Canvas 게이지)
```

## 알려진 제한

- 실차 ECU·실제 ELM327로의 연동은 이 빌드 환경에서 검증하지 못했습니다 (데모 모드로만 동작 확인).
- Wi-Fi 어댑터는 `192.168.0.10:35000` 기본값이며, 폰이 어댑터 AP에 붙어 있어야 합니다.
- CSV는 Android 10 이상에서 `Downloads/CarScanner/`로 내보내고 공유 시트를 띄웁니다.
  Android 8~9에서는 앱 전용 폴더(`Android/data/com.leejimin.carscanner/files/recordings`)에 저장됩니다.
- 순간 연비는 정상 연소(λ=1) 가정의 계산값이며, ECU의 정확한 분사량이 아닙니다.
- 화면이 보이지 않고 CSV 녹화도 하지 않을 때는 어댑터 폴링을 멈춰 배터리 소모를 줄입니다.
  (연결은 유지되므로 앱으로 돌아오면 바로 값이 갱신됩니다.)
