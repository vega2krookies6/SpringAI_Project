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
| `src/main/resources/application.properties` | `spring.ai.openai.chat.model` — `ModelInfoController`·`OpenAIService`가 `@Value`로 읽어 응답에 표시 |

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
| `QuestionController` | `@RestController` | 질문(JSON)을 받아 `OpenAIService`에 위임 |
| `OpenAIService` | `@Service` | `ChatModel`로 직접 호출: `Prompt` 생성 → `call()` → `ChatResponse`에서 텍스트 추출 |
| `models/Question` | record | 요청 본문 `{"question": "..."}` |
| `models/Answer` | record | 응답 본문 `{"answer": "..."}` |

## 3. 파악 순서

1. **`ModelInfoController`** — 실제로 어떤 구현체(`OpenAiChatModel`)가 주입됐는지 먼저 확인합니다.
2. **`QuestionController` → `OpenAIService`** — `ChatModel` 호출 코드를 봅니다.
   ```java
   Prompt prompt = new PromptTemplate(question.question()).create();
   ChatResponse response = chatModel.call(prompt);
   return new Answer(response.getResult().getOutput().getText());
   ```
3. chap01의 `ChatController.generate()`와 나란히 놓고 비교합니다. 같은 일을 하는데 코드 양이 얼마나 다른지가 핵심입니다.

## 4. 테스트 URL

| 메서드 | URL | 설명 |
|---|---|---|
| GET | `http://localhost:8080/api/chatmodelinfo` | 구현 클래스 · 모델명 조회 (LLM 호출 없음) |
| POST | `http://localhost:8080/api/ask` | `Content-Type: application/json`, Body `{"question": "Spring AI는 무엇인가요?"}` |

```powershell
curl.exe -X POST "http://localhost:8080/api/ask" -H "Content-Type: application/json" -d "{\"question\": \"Spring AI는 무엇인가요?\"}"
```

## 5. 관찰 포인트

- `ChatResponse`에는 텍스트 외에 토큰 사용량·종료 사유 같은 메타데이터도 들어 있습니다.
  실무에서는 대부분 `ChatClient`를 쓰지만, 메타데이터가 필요할 때 이 구조를 알아야 합니다.
  (chap03의 `PromptRunner`가 `.chatResponse()`로 토큰 수를 꺼내는 방식이 이 원리입니다.)
