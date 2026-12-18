# 찬찬히

“치킨은 어떻게 시켜?”처럼 하고 싶은 일을 말하거나 글로 입력하면, 찬찬히가 현재 스마트폰 화면에서 다음에 누를 곳을 알려 줍니다. 사용자가 직접 누르거나 밀면 바뀐 화면을 다시 읽고 다음 동작을 손 모양과 글, 음성으로 안내합니다.

**Android 8.0 이상** · Kotlin · Jetpack Compose · 버전 0.4.75 (79)

## 앱 실행하기

Android Studio에서 저장소 루트를 열고 JDK 17 이상과 Android SDK Platform 36을 준비합니다. 앱 모듈은 `app04` 하나입니다.

처음 사용해 볼 때는 **Build Variants**에서 `practice`를 선택하고 실행합니다. 설문 참여 없이 앱 안의 연습 메모에서 **글자 크게**를 눌러 안내 방식을 확인할 수 있습니다.

다른 앱에서 안내를 받으려면 휴대폰의 접근성 설정에서 **찬찬히 화면 안내**를 켭니다. 음성으로 요청할 때는 마이크 권한을 허용합니다. 실시간 AI 안내에는 인터넷과 팀 서버 연결이 필요합니다.

## 빌드와 단위 테스트

저장소 루트에서 실행합니다. Windows에서 빌드한 연습용 APK는 `app04/build/outputs/apk/practice/app04-practice.apk`에 생성됩니다.

```powershell
.\gradlew.bat :app04:assemblePractice :app04:testDebugUnitTest
```

macOS와 Linux에서는 다음 명령을 사용합니다.

```sh
./gradlew :app04:assemblePractice :app04:testDebugUnitTest
```

사용자 테스트에 사용한 참여 등록과 세 가지 과제 흐름은 `:app04:assembleDebug`로 빌드합니다. 연구용 앱은 `dev.ccomet.chanchanhi`, 연습용 앱은 `dev.ccomet.chanchanhi.practice`로 같은 기기에 함께 설치할 수 있습니다.

## 주요 소스

| 경로 | 역할 |
| --- | --- |
| [MainActivity.kt](app04/src/main/java/dev/ccomet/chanchanhi04/MainActivity.kt) | 앱 시작, 첫 설정, 요청 화면 |
| [agent](app04/src/main/java/dev/ccomet/chanchanhi04/agent/) | 사용자 요청과 현재 화면을 바탕으로 다음 동작 결정 |
| [platform](app04/src/main/java/dev/ccomet/chanchanhi04/platform/) | 접근성 서비스, 화면 읽기, 안내창과 손동작 표시 |
| [voice](app04/src/main/java/dev/ccomet/chanchanhi04/voice/) | 음성 입력과 인식 |
| [단위 테스트](app04/src/test/) 및 [기기 테스트](app04/src/androidTest/) | 안내 동작, 설정 및 사용자 테스트 흐름 검증 |

[개인정보처리방침](app04/src/main/assets/privacy-policy.txt) · [AI 중계 서버 소스 (0.4.75)](https://github.com/ccomet0810/chanchanhi-android/tree/9b9c81e86dc502d0da8da092637f9a2c09b7aef5/subscription-bridge)
