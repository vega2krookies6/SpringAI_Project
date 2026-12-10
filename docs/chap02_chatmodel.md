# chap02_chatmodel — ChatModel 직접 호출

> 대응 강의 슬라이드: S02_ChatModel_심화 (S5·S6)
> 소스 위치: `src/main/java/dev/first/myspringai/chap02_chatmodel`
> 목표: `ChatClient` 아래에 있는 저수준 인터페이스 `ChatModel`을 직접 써 보고, 두 계층의 차이를 이해한다.

<!-- prereq:start -->
## 준비물

**의존성 (`pom.xml`)** — chap01과 같습니다. 추가 의존성 없음.

| artifactId | 용도 |
|---|---|
| `spring-boot-starter-webmvc` | REST API (`@RestController`) |
| `spring-ai-starter-model-openai` | `ChatClient` · `ChatModel` 등 OpenAI 연동 (버전은 `spring-ai-bom` 2.0.3이 관리) |

**파일 · 디렉토리**

| 경로 | 용도 |
|---|---|
| `src/main/resources/application.properties` | `spring.ai.openai.chat.model` — `ModelInfoController`·`QuestionService`가 `@Value`로 읽어 응답에 표시 |

**외부 준비**: 환경 변수 `OPENAI_API_KEY`

> ⚠️ 현재 `pom.xml`에는 chap05의 pgvector 의존성이 들어 있어, **이 장을 실행할 때도 Docker Desktop이 켜져 있어야 앱이 시작됩니다.** DB 없이 실습하려면 `git checkout chap04-done`으로 chap04 시점 소스를 쓰세요.
<!-- prereq:end -->

## 1. ChatModel vs ChatClient (S5·S6)

| 구분 | `ChatModel` (모델 계층) | `ChatClient` (애플리케이션 계층) |
|---|---|---|
| 성격 | LLM 제공자를 추상화한 저수준 인터페이스 | `ChatModel`을 감싼 플루언트 API |
| 호출 | `chatModel.call(new Prompt(...))` | `chatClient.prompt().user(...).call()` |
| 결과 | `ChatResponse`에서 텍스트를 직접 꺼냄 | `.content()` / `.entity()`로 바로 꺼냄 |
| 구현체 | `OpenAiChatModel` 등 (스타터가 Bean으로 자동 구성) | — |

## 2. 클래스 구성

| 클래스 | 종류 | 역할 |
|---|---|---|
| `ModelInfoController` | `@RestController` | 주입된 `ChatModel` 구현 클래스와 모델명 확인 |
| `QuestionController` | `@RestController` | 질문을 받아 `QuestionService`에 위임 (POST JSON · GET 텍스트) |
| `QuestionService` | `@Service` | `ChatModel`로 직접 호출: `Prompt` 생성 → `call()` → `ChatResponse`에서 텍스트 추출 |
| `models/Question` | record | 요청 본문 `{"question": "..."}` |
| `models/Answer` | record | 응답 본문 `{"answer": "..."}` |

## 3. 파악 순서

1. **`ModelInfoController`** — 실제로 어떤 구현체(`OpenAiChatModel`)가 주입됐는지 먼저 확인합니다.
2. **`QuestionController` → `QuestionService`** — `ChatModel` 호출 코드를 봅니다.
   ```java
   Prompt prompt = new PromptTemplate(question.question()).create();
   ChatResponse response = chatModel.call(prompt);
   return new Answer(response.getResult().getOutput().getText());
   ```
3. chap01의 `ChatController.generate()`와 나란히 놓고 비교합니다. 같은 일을 하는데 코드 양이 얼마나 다른지가 핵심입니다.
4. **`QuestionController`의 POST · GET 두 메서드** — 같은 호출을 다른 API 스타일로 노출한 차이를 봅니다 (5장).

## 4. 테스트 URL

| 메서드 | URL | 설명 |
|---|---|---|
| GET | `http://localhost:8080/api/chatmodelinfo` | 구현 클래스 · 모델명 조회 (LLM 호출 없음) |
| POST | `http://localhost:8080/api/ask` | `Content-Type: application/json`, Body `{"question": "Spring AI는 무엇인가요?"}` → `Answer` JSON |
| GET | `http://localhost:8080/api/ask?question=Spring AI는 무엇인가요?` | 텍스트로 응답. 콘솔에 `ChatModel` 구현체 · 모델명 출력 |

```powershell
# POST — JSON 본문
curl.exe -X POST "http://localhost:8080/api/ask" -H "Content-Type: application/json" -d "{\"question\": \"Spring AI는 무엇인가요?\"}"

# GET — 쿼리 파라미터 (한글은 --data-urlencode 로 인코딩)
curl.exe -G "http://localhost:8080/api/ask" --data-urlencode "question=Spring AI는 무엇인가요?"
```

## 5. 같은 호출, 두 가지 API 스타일 — POST vs GET

`QuestionController`는 같은 `ChatModel` 호출을 두 가지 방식으로 노출합니다.

```java
@PostMapping("/ask")   // JSON 본문 → Answer(JSON)       — QuestionService.getAnswer(Question)
public Answer askQuestion(@RequestBody Question question) { ... }

@GetMapping("/ask")    // 쿼리 파라미터 → 텍스트          — QuestionService.getAnswer(String)
public String askQuestionText(@RequestParam String question) { ... }
```

경로가 같아도 HTTP 메서드가 다르므로 충돌하지 않습니다.

| 구분 | `POST /api/ask` (JSON → `Answer`) | `GET /api/ask?question=...` (텍스트) |
|---|---|---|
| 테스트 방법 | curl · Postman · 프론트 코드가 필요 | **브라우저 주소창만으로** 바로 확인 |
| 질문 길이 | 사실상 제한 없음 | URL 길이 제한(보통 수천 자). 긴 문서·프롬프트는 어려움 |
| 인코딩 | JSON 문자열이라 특수문자가 그대로 전달됨 | `&` `#` `+` · 한글 등은 URL 인코딩 필요 |
| 노출 위치 | 본문이라 접속 로그 · 브라우저 기록에 남지 않음 | 질문이 **서버 접속 로그 · 브라우저 기록 · 프록시 로그**에 그대로 남음 (개인정보 주의) |
| HTTP 의미 | "작업 요청" — 캐시 · 자동 재시도 대상이 아님 | "조회"로 간주 — 미리 가져오기 · 캐시 · 재시도로 **LLM이 의도치 않게 다시 호출**될 수 있음 (비용) |
| 확장성 | `Question`에 `conversationId` · `temperature` 등 필드 추가가 쉬움 | 파라미터가 늘수록 URL이 복잡해짐 |
| 응답 형식 | `Answer` JSON — 나중에 `model` · `tokens` 필드를 추가해도 기존 클라이언트가 깨지지 않음 | 단순 문자열 — 메타데이터를 덧붙일 곳이 없음 |

**어느 쪽을 쓸까?**
- **실서비스 · 프론트 연동 → POST + JSON** (요청 · 응답을 record로 정의). 입력 검증(빈 질문 → 400)도 `Question`에 붙이기 쉽습니다.
- **강의 실습 · 빠른 확인 → GET**도 무방합니다. 이 프로젝트의 다른 장 API가 대부분 GET인 것도 브라우저로 바로 실습하기 위해서입니다.

## 6. 관찰 포인트

- `ChatResponse`에는 텍스트 외에 토큰 사용량·종료 사유 같은 메타데이터도 들어 있습니다.
  실무에서는 대부분 `ChatClient`를 쓰지만, 메타데이터가 필요할 때 이 구조를 알아야 합니다.
  (chap03의 `PromptRunner`가 `.chatResponse()`로 토큰 수를 꺼내는 방식이 이 원리입니다.)
