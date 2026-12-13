# Advisor 가이드 — 역할과 종류

> 기준 버전: Spring AI 2.0.3
> API 문서: [org.springframework.ai.chat.client.advisor](https://docs.spring.io/spring-ai/docs/2.0.3/api/org/springframework/ai/chat/client/advisor/package-summary.html) · [advisor.api](https://docs.spring.io/spring-ai/docs/2.0.3/api/org/springframework/ai/chat/client/advisor/api/package-summary.html)
> 관련 장: chap02_chatmodel_advanced (대화 기억) · chap05_rag_pipeline (RAG) · chap08_tool_mcp (Tool Calling)

## 1. Advisor란?

Advisor는 `ChatClient`에서 **LLM을 호출하기 전과 후에 끼어드는 인터셉터**입니다.
Servlet Filter나 Spring AOP의 `@Around`와 같은 개념으로, 비즈니스 코드를 고치지 않고 요청·응답에 공통 기능을 덧붙입니다.

```
ChatClient.prompt().user(...).call()
        │
        ▼  요청(ChatClientRequest)
 ┌──────────────┐  ┌──────────────┐  ┌──────────────┐
 │ Advisor A    │→ │ Advisor B    │→ │ ChatModel    │ → LLM
 │ (before)     │  │ (before)     │  │ CallAdvisor  │
 │ (after)      │← │ (after)      │← │ (마지막 고리) │ ← 응답
 └──────────────┘  └──────────────┘  └──────────────┘
        ▲  응답(ChatClientResponse)
```

| Advisor가 하는 일 | 예시 |
|---|---|
| 요청 **보강** (before) | 대화 이력 주입, 검색한 문서(RAG) 주입 |
| 요청 **차단** | 금칙어가 있으면 LLM을 호출하지 않고 바로 응답 |
| 응답 **후처리** (after) | 이번 대화를 메모리에 저장, 로그 기록 |
| 호출 **반복** | Tool 호출 루프, 구조화 출력 검증 실패 시 재시도 |

## 2. 등록 방법

```java
// ① 기본 등록 — 이 ChatClient로 하는 모든 호출에 적용
ChatClient chatClient = builder
        .defaultAdvisors(
                MessageChatMemoryAdvisor.builder(chatMemory).build(),
                SimpleLoggerAdvisor.builder().build())
        .build();

// ② 요청별 등록 · 파라미터 전달 — 이번 호출에만 적용
chatClient.prompt()
        .user(message)
        .advisors(a -> a.param(ChatMemory.CONVERSATION_ID, conversationId))
        .call()
        .content();
```

- `advisors(a -> a.param(key, value))`로 넘긴 값은 Advisor가 컨텍스트에서 꺼내 씁니다. 예를 들어 대화 기억 Advisor는 `CONVERSATION_ID`로 어느 대화의 이력을 넣을지 정합니다.
- Advisor는 `call()`과 `stream()`에 똑같이 적용됩니다.

## 3. 실행 순서 — `getOrder()`

모든 Advisor는 `Ordered`를 구현합니다. **값이 작을수록 먼저 실행**됩니다.

- 요청은 order가 작은 Advisor부터 거쳐 갑니다.
- 응답은 그 **역순**으로 돌아옵니다 (스택 구조).

| 상수 | 값 | 의미 |
|---|---|---|
| `Advisor.DEFAULT_CHAT_MEMORY_PRECEDENCE_ORDER` | `HIGHEST_PRECEDENCE + 200` | 대화 기억 Advisor의 기본 순서 |
| `ToolCallingAdvisor.DEFAULT_ORDER` | `HIGHEST_PRECEDENCE + 300` | Tool 호출 루프 Advisor의 기본 순서 |

> 예: 기억 → RAG 순서로 실행되어야 이력과 검색 문서가 모두 들어갑니다. 순서가 중요하면 각 Builder의 `order(int)`로 직접 지정합니다.

## 4. 핵심 인터페이스 (`advisor.api` 패키지)

| 인터페이스 | 역할 |
|---|---|
| `Advisor` | 모든 Advisor의 부모. `getName()` + `getOrder()` |
| `CallAdvisor` | `call()` 흐름용. `adviseCall(request, chain)` |
| `StreamAdvisor` | `stream()` 흐름용. `adviseStream(request, chain)` → `Flux` |
| `BaseAdvisor` | Call·Stream을 함께 구현하는 편의 인터페이스. **`before()`·`after()`만 구현하면 됨** |
| `CallAdvisorChain` · `StreamAdvisorChain` | 다음 Advisor로 요청을 넘기는 체인 (`chain.nextCall(request)`) |
| `AdvisorChain` · `BaseAdvisorChain` | 체인 공통 인터페이스 |
| `BaseChatMemoryAdvisor` | 대화 기억 Advisor의 공통 인터페이스 |
| `MemoryAdvisor` | 메모리 수명주기를 담당하는 Advisor 표시용 (marker) |
| `ToolAdvisor` | Tool 호출 수명주기를 담당하는 Advisor 표시용 (marker) |

## 5. 기본 제공 Advisor

### 5-1. 실습에서 쓰는 것

| Advisor | 패키지 · 의존성 | 역할 | 프로젝트 사용 위치 |
|---|---|---|---|
| `MessageChatMemoryAdvisor` | `advisor` (기본 포함) | `ChatMemory`에서 대화 이력을 꺼내 **메시지 목록으로** 프롬프트에 주입하고, 응답 후 이번 대화를 저장 | chap02_chatmodel_advanced `config/ChatConfig.java` |
| `QuestionAnswerAdvisor` | `advisor.vectorstore` (`spring-ai-vector-store-advisor`) | 질문으로 `VectorStore`를 검색해 찾은 문서를 프롬프트에 주입 (검색 → 주입 → 생성을 한 번에) | chap05_rag_pipeline `query/RagService.java` |

### 5-2. 그 밖의 Advisor

| Advisor | 패키지 | 역할 |
|---|---|---|
| `VectorStoreChatMemoryAdvisor` | `advisor.vectorstore` | 대화 이력을 `VectorStore`에 저장하고, **질문과 유사한 과거 대화만** 검색해 주입 (긴 대화에 유리) |
| `SafeGuardAdvisor` | `advisor` | 사용자 입력에 금칙어가 있으면 **LLM 호출을 막고** 정해진 응답을 반환 |
| `SimpleLoggerAdvisor` | `advisor` | 요청·응답을 DEBUG 로그로 출력 (디버깅용) |
| `StructuredOutputValidationAdvisor` | `advisor` | 구조화 출력(JSON)을 스키마로 검증하고, 실패하면 오류를 알려 주며 **재요청** (`maxRepeatAttempts`) |
| `ToolCallingAdvisor` | `advisor` | 모델 내부의 Tool 실행 대신, **Tool 호출 루프를 Advisor 체인 안에서** 수행 (다른 Advisor가 각 반복에 관여 가능) |
| `ToolCallAdvisor` | `advisor` | ⚠️ 2.0.0부터 deprecated(forRemoval) → `ToolCallingAdvisor` 사용 |
| `ChatModelCallAdvisor` · `ChatModelStreamAdvisor` | `advisor` | 체인의 **마지막 고리**. 실제로 `ChatModel`을 호출함 (직접 등록하지 않음, `ChatClient`가 자동 추가) |

### 5-3. 보조 클래스

| 클래스 | 역할 |
|---|---|
| `DefaultAroundAdvisorChain` | `BaseAdvisorChain`의 기본 구현 |
| `AdvisorUtils` | Advisor 관련 유틸리티 |
| `UsageAccumulator` | Tool 루프·검증 재시도처럼 **모델을 여러 번 호출**할 때 토큰 사용량을 누적해, 최종 응답에 전체 합계를 보고 |
| `LastMaxTokenSizeContentPurger` | 메시지·문서 목록을 최대 토큰 수에 맞게 잘라 냄 |

> 별도 모듈: `RetrievalAugmentationAdvisor`(`spring-ai-rag`)는 질의 변환·확장·문서 후처리까지 조립하는 모듈형 RAG Advisor입니다. 이 프로젝트에는 의존성이 없습니다.

## 6. 사용 예시

```java
// 금칙어 차단 — LLM 호출 전에 막으므로 비용도 들지 않음
SafeGuardAdvisor safeGuard = SafeGuardAdvisor.builder()
        .sensitiveWords(List.of("주민등록번호", "비밀번호"))
        .failureResponse("민감한 정보는 다룰 수 없습니다.")
        .order(0)
        .build();

// 요청·응답 로그 — application.properties에 아래 설정이 있어야 출력됨
// logging.level.org.springframework.ai.chat.client.advisor=DEBUG
SimpleLoggerAdvisor logger = SimpleLoggerAdvisor.builder().build();

// 구조화 출력 검증 + 최대 3회 재요청
StructuredOutputValidationAdvisor validator = StructuredOutputValidationAdvisor.builder()
        .outputType(Movie.class)
        .maxRepeatAttempts(3)
        .build();

ChatClient chatClient = builder.defaultAdvisors(safeGuard, logger).build();
```

## 7. 직접 만들기 — `BaseAdvisor`

`before()`와 `after()`만 구현하면 Call·Stream 양쪽에 적용됩니다.

```java
/** 요청·응답 사이의 처리 시간을 로그로 남기는 Advisor 예시 */
@Slf4j
public class TimingAdvisor implements BaseAdvisor {
    private static final String START_KEY = "timing.start";

    @Override
    public ChatClientRequest before(ChatClientRequest request, AdvisorChain chain) {
        // 컨텍스트에 시작 시각을 담아 after()로 전달
        return request.mutate().context(START_KEY, System.currentTimeMillis()).build();
    }

    @Override
    public ChatClientResponse after(ChatClientResponse response, AdvisorChain chain) {
        long start = (long) response.context().get(START_KEY);
        log.info("LLM 처리 시간: {} ms", System.currentTimeMillis() - start);
        return response;
    }

    @Override
    public int getOrder() {
        return 0;   // 값이 작을수록 먼저 실행
    }
}
```

> 요청을 **차단**하거나 **반복 호출**하려면 `BaseAdvisor` 대신 `CallAdvisor`를 직접 구현합니다. `adviseCall()` 안에서 `chain.nextCall(request)`를 호출하지 않으면 차단, 여러 번 호출하면 반복입니다.

## 8. 이 프로젝트에서 Advisor를 쓰지 않은 곳과 그 이유

| 위치 | Advisor 대신 직접 처리한 이유 |
|---|---|
| chap04 `MiniRagDemo` | RAG 내부(검색 → 주입 → 생성)를 눈으로 보기 위해 단계별로 직접 구현 |
| chap06 `RagAnswerService` | 평가에는 "그때 사용한 근거 문서"가 필요하므로 직접 검색 |
| chap07 `RecommendationService` | 근거 검증·HITL 라우팅을 위해 검색 결과를 코드에서 다뤄야 함 |
| chap03 `PromptInjectionService` | 프롬프트 수준 방어를 먼저 학습 (Advisor 가드레일은 `SafeGuardAdvisor` 참고) |

## 9. 정리

- Advisor = **`ChatClient`의 요청/응답 확장점**. 한 번 만들어 `defaultAdvisors()`로 붙이면 모든 호출에 적용됩니다.
- 순서는 `getOrder()`. 작은 값이 요청을 먼저 받고, 응답은 나중에 받습니다.
- 대화 기억 · RAG · 가드레일 · 로그 · Tool 루프 · 출력 검증이 모두 같은 구조로 만들어집니다.
