# 찬찬히

찬찬히는 스마트폰 조작이 익숙하지 않은 사용자가 원하는 일을 직접 할 수 있도록 돕는 Android 앱입니다. 음성이나 글로 요청하면 현재 화면에서 다음에 누르거나 밀 곳을 손 모양, 글, 음성으로 안내합니다.

| 버전 | 빌드 번호 | 패키지 | 지원 기기 |
| --- | --- | --- | --- |
| 0.4.74 | 78 | `dev.ccomet.chanchanhi` | Android 8.0 이상 |

기본 모드와 큰 글씨 모드 중 하나를 선택할 수 있습니다. 이전에 성공한 안내는 현재 화면에서 같은 항목을 찾을 수 있을 때 다시 사용합니다.

## 실험과 연습

연구용 앱에서는 참여 안내와 동의 절차를 거쳐 접근성 설정, 기본 디지털 어시스턴트 변경, 갤러리 자동 회전 설정을 진행합니다. 과제마다 난이도를 평가하고 의견을 남길 수 있습니다. 갤러리 과제의 완료 여부는 참가자가 직접 표시합니다.

설문에 참여하지 않고 화면 안내를 연습하려면 `./gradlew :app04:assemblePractice`로 연습용 앱을 빌드합니다. 연습용 앱은 패키지 이름 끝에 `.practice`가 붙어 연구용 앱과 함께 설치할 수 있습니다.

## 빌드

Android Studio에서 저장소 루트를 열고 Android SDK Platform 36과 JDK 17 이상을 준비합니다. Windows에서는 다음 명령으로 디버그 APK를 만들고 단위 테스트를 실행합니다.

```powershell
.\gradlew.bat :app04:assembleDebug :app04:testDebugUnitTest
```

macOS와 Linux에서는 `./gradlew`를 사용합니다. 빌드한 APK는 `app04/build/outputs/apk/debug/app04-debug.apk`에 생성됩니다. 설치 후 앱의 안내에 따라 **찬찬히 화면 안내** 접근성 서비스를 켭니다.

## 저장소 구성

| 경로 | 내용 |
| --- | --- |
| [app04](app04/) | Android 앱, 안내 엔진, 화면과 음성 안내, 단위·기기 테스트 |
| [research-protocol](research-protocol/) | 앱이 읽는 연구 참여 동의, 설문 및 미션 정의 |
| [research-console/test/fixtures](research-console/test/fixtures/) | Android 단위 테스트에서 사용하는 연구 흐름 예시 |
| [subscription-bridge](subscription-bridge/) | AI 안내 요청을 중계하는 서버와 계약 테스트 |

화면 정보와 이미지 처리, 동의 및 보관에 관한 설명은 [앱 개인정보처리방침](app04/src/main/assets/privacy-policy.txt)에 있습니다.
