# chap01_chatclient — ChatClient 첫 호출

> 대응 강의 슬라이드: S01_SpringAI_시작 (S17~S23)
> 소스 위치: `src/main/java/dev/first/myspringai/chap01_chatclient`
> 목표: `ChatClient` 체인 `prompt() → user() → call()/stream() → content()`를 직접 호출해 본다.

<!-- prereq:start -->
## 준비물

**의존성 (`pom.xml`)**

| artifactId | 용도 |
|---|---|
| `spring-boot-starter-webmvc` | REST API (`@RestController`) |
| `spring-ai-starter-model-openai` | `ChatClient` · `ChatModel` 등 OpenAI 연동 (버전은 `spring-ai-bom` 2.0.3이 관리) |

**파일 · 디렉토리**

| 경로 | 용도 |
|---|---|
| `src/main/resources/application.properties` | `spring.ai.openai.api-key=${OPENAI_API_KEY}`, `spring.ai.openai.chat.model`, `spring.ai.openai.chat.temperature` |
| `src/main/resources/static/chat-stream.html` | 스트리밍(`/api/stream`) 확인용 웹 페이지 — `http://localhost:8080/chat-stream.html` |

**외부 준비**
- 환경 변수 `OPENAI_API_KEY`
- `AiRunner`(콘솔 실습)를 돌릴 때만 실행 인자 `--airunner`

> ⚠️ 현재 `pom.xml`에는 chap05의 pgvector 의존성이 들어 있어, **이 장을 실행할 때도 Docker Desktop이 켜져 있어야 앱이 시작됩니다.** DB 없이 실습하려면 `git checkout chap04-done`으로 chap04 시점 소스를 쓰세요.
<!-- prereq:end -->

## 1. 클래스 구성

| 클래스 | 종류 | 슬라이드 | 역할 |
|---|---|---|---|
| `AiRunner` | `ApplicationRunner` | S17·S18 | `--airunner` 인자를 주고 앱을 시작하면 LLM에 한 번 질문하고 콘솔에 출력 |
| `ChatController` | `@RestController` | S20·S23 | 첫 REST API와 스트리밍 API |

두 클래스 모두 `ChatClient.Builder`를 주입받아 `builder.build()`로 `ChatClient`를 만듭니다.
`ChatClient.Builder`는 OpenAI 스타터가 자동 구성해 주는 Bean입니다.

## 2. 파악 순서

1. **`AiRunner`** — 가장 짧은 호출 예제입니다. 체인 4단계만 보면 됩니다.
   ```java
   chatClient.prompt().user("Spring AI를 한 문장으로 정의해줘").call().content();
   ```
   `--airunner` 인자를 줄 때만 실행됩니다.
   ```powershell
   .\mvnw.cmd spring-boot:run "-Dspring-boot.run.arguments=--airunner"
   ```
   IntelliJ에서는 Run Configuration > Program arguments에 `--airunner`를 넣습니다.
2. **`ChatController`의 `/api/chat`** — 같은 호출을 REST API로 노출합니다.
3. **`ChatController`의 `/api/stream`** — `call()` 대신 `stream()`을 쓰면 `Flux<String>`으로 토큰이 흘러옵니다.
4. **`/api/mapresponse`, `/api/chat-with-prompt`** — 슬라이드 밖 확장 예제입니다. 변수 바인딩은 chap03(S8)에서 본격적으로 다룹니다.

## 3. 테스트 URL

| 메서드 | URL | 설명 |
|---|---|---|
| GET | `http://localhost:8080/api/chat?message=Spring AI는 무엇입니까?` | 기본 질의응답 (S20) |
| GET | `http://localhost:8080/api/stream?question=Spring AI의 장점을 알려줘` | SSE 스트리밍, 한국어 고정 (S23) |
| GET | `http://localhost:8080/api/mapresponse?topic=RAG` | `{topic}` 바인딩 후 JSON 응답 |
| GET | `http://localhost:8080/api/chat-with-prompt?subject=Spring Boot` | `PromptTemplate`으로 프롬프트 생성 |

스트리밍은 브라우저로 열거나 curl의 `-N`(버퍼링 끔) 옵션으로 확인합니다.
```powershell
curl -N -G "http://localhost:8080/api/stream" --data-urlencode "question=Spring AI의 장점을 알려줘"
```

**화면으로 확인 — `http://localhost:8080/chat-stream.html`**
- 질문을 입력하고 **스트리밍 질문**을 누르면 답변이 조각 단위로 이어 붙습니다. "첫 조각 도착"과 "전체 완료" 시간이 표시됩니다.
- **일반 호출과 비교**를 누르면 같은 질문을 `/api/chat`(`call()`)로 보내, 전체 답변이 한 번에 도착하는 것과 비교할 수 있습니다. 이때 LLM 호출이 1회 더 발생합니다.
- 파일 위치: `src/main/resources/static/chat-stream.html` (`static/` 아래 파일은 Spring Boot가 자동으로 제공)

## 4. 관찰 포인트

- `call()`은 답이 다 만들어진 뒤 한 번에 오고, `stream()`은 첫 토큰부터 바로 옵니다.
- `/api/stream`은 `.system("한국어로 답변하세요")`로 응답 언어를 고정합니다. 이 한 줄을 지우고 영어로 질문하면 차이를 볼 수 있습니다.
- 옵션(model · temperature · max-tokens)은 `application.properties`에 있습니다 (S21·S22).
- (선택) 설정 3줄만 바꾸면 채팅 모델을 **Upstage Solar Pro 4**로 교체할 수 있습니다. 코드는 그대로입니다. → [upstage_guide.md](upstage_guide.md)

## 5. 주의 사항

- **`AiRunner`는 `--airunner` 인자가 있을 때만 실행됩니다.**
  인자 없이 앱을 띄우면 아무것도 출력하지 않습니다. `--` 없이 `airunner`만 주면 옵션으로 인식되지 않습니다.
- **401 / 429 오류** (S24)
  - `401 Unauthorized` : API Key 오타 또는 환경 변수 미적용 → IDE 재시작 후 다시 확인
  - `429 Too Many Requests` : 크레딧 소진 또는 호출 한도 초과 → OpenAI Billing 확인
