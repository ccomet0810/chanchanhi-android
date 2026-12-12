# 찬찬히 AI 연결 브리지

Android 앱에서 보내는 화면 안내 요청을 검증하고 AI 응답을 앱의 안내 형식으로 돌려줍니다. 안내 손동작 계약은 [guidance-v04-motion.schema.json](guidance-v04-motion.schema.json)에 있습니다.

Node.js 24 이상에서 이 폴더를 열고 다음 명령으로 의존성을 설치하고 테스트합니다.

```sh
npm ci
npm test
```

로컬 브리지는 `npm start`로 실행합니다. 실제 모델 요청에는 별도의 계정 연결과 인증이 필요합니다.
