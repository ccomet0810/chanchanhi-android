# 찬찬히

찬찬히는 스마트폰 조작이 익숙하지 않은 사용자가 원하는 일을 직접 할 수 있도록 돕는 Android 앱입니다. 음성이나 글로 요청하면 현재 화면에서 다음에 누르거나 밀 곳을 손 모양, 글, 음성으로 안내합니다.

| 버전 | 빌드 번호 | 패키지 | 지원 기기 |
| --- | --- | --- | --- |
| 0.4.62 | 66 | `dev.ccomet.chanchanhi` | Android 8.0 이상 |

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
