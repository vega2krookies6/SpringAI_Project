# chap08_tool_mcp — Tool Calling과 MCP

> 대응 강의 슬라이드: S08_ToolCalling과MCP
> 소스 위치: `src/main/java/dev/first/myspringai/chap08_tool_mcp`
> 목표: LLM이 외부 시스템을 쓰게 만든다. `@Tool`로 자바 메서드를 직접 노출하고(Part 1), MCP 서버의 도구를 설정만으로 연결한다(Part 2).

<!-- prereq:start -->
## 준비물

**의존성 (`pom.xml`)**

| artifactId | 용도 | 필요한 Part |
|---|---|---|
| `spring-ai-starter-model-openai` | `@Tool` · `@ToolParam` · `ChatClient.defaultTools()` | Part 1 · 2 |
| `spring-ai-starter-mcp-client` | MCP 클라이언트 (stdio 연결, `ToolCallbackProvider` 자동 등록) | Part 2 |

- `@Tool`은 별도 의존성이 필요 없습니다. MCP 클라이언트만 추가합니다.

**파일 · 디렉토리**

| 경로 | 용도 |
|---|---|
| `mcp-docs/` (프로젝트 루트) | MCP filesystem 서버가 접근할 수 있는 **유일한** 폴더 (git 포함) |
| `mcp-docs/meeting-notes.md` | Part 2 실습용 예제 회의록 |
| `src/main/resources/application.properties` | `spring.ai.mcp.client.*` (Part 2), `demo.current-user` (Part 1 주문 조회의 인증 주체) |

**외부 준비**

| 항목 | Part 1 (@Tool) | Part 2 (MCP) |
|---|---|---|
| 환경 변수 `OPENAI_API_KEY` | 필요 | 필요 |
| 환경 변수 `MCP_ENABLED=true` | — | 필요 (기본값 false) |
| Node.js (`npx`) | — | 필요 (`@modelcontextprotocol/server-filesystem`을 자동 다운로드·실행) |
| 환경 변수 `MCP_FS_PATH` | — | 선택 (기본 `./mcp-docs`, 폴더가 반드시 있어야 함) |

> ⚠️ 현재 `pom.xml`에 pgvector 의존성이 있어 이 장도 **Docker Desktop이 켜져 있어야** 앱이 시작됩니다.
<!-- prereq:end -->

## 1. Tool Calling 원리 (S5)

```
① 도구 목록 전달 → ② LLM이 "이 함수를 이 인자로 불러줘" 요청(JSON) 반환
→ ③ 우리 앱(Spring AI)이 자바 메서드 실행 → ④ 결과를 LLM에 다시 전달 → 최종 답변
```

- **실행 주체는 언제나 우리 애플리케이션**입니다. 그래서 권한 검증은 Tool 안에서 합니다.
- LLM 호출이 **2회** 발생합니다 (도구 선택 + 최종 답변). 비용과 지연을 고려하세요.

## 2. 클래스 구성

### 전체 흐름

```text
[Part 1 — @Tool] GET /api/tool/ask?q=...
   ToolController (defaultTools(weatherTools, orderTools))
      ① 질문 + 도구 목록(@Tool description)을 LLM에 전달
      ② LLM이 "이 도구를 이 인자로 불러줘" 요청 (LLM 1회)
      ③ Spring AI가 자바 메서드 실행
           WeatherTools : 도시 날씨 조회 (가짜 데이터)
           OrderTools   : 인증 주체(demo.current-user) 본인 주문만 조회
      ④ 도구 결과를 LLM에 다시 전달 → 최종 답변 (LLM 2회째)

[비교] GET /api/tool/ask-notool?q=...  → 같은 질문을 도구 없이 → 모른다고 하거나 지어냄

[Part 2 — MCP] GET /api/mcp/ask?q=...  (MCP_ENABLED=true 일 때만)
   application.properties (spring.ai.mcp) → npx로 filesystem MCP 서버 실행
   → MCP 서버가 도구 목록 제공(ToolCallbackProvider)
   → McpController가 @Tool과 같은 defaultTools(...)로 등록 → 이후 ①~④ 동일
```

> 핵심: **@Tool은 도구를 코드로 작성**, **MCP는 외부 서버의 도구를 설정으로 연결**한다.
> 어느 쪽이든 도구를 실행하는 주체는 LLM이 아니라 **우리 애플리케이션**이다 → 권한 검증은 도구 안에서.

### 클래스 목록

| 패키지 | 클래스 | 슬라이드 | 역할 |
|---|---|---|---|
| `tools` | `WeatherTools` | S6 · S7 실습 1 | 날씨 조회 Tool (가짜 데이터: 서울·부산·제주) |
| `tools` | `OrderTools` | S8 실습 2 · S9 | 주문 조회 Tool. 인증 주체(`demo.current-user`)의 주문만 조회 |
| `controller` | `ToolController` | S5 · S6 | `/api/tool/*` — Tool 있는 답변 vs 없는 답변 비교 |
| `controller` | `McpController` | S11 · S12 | `/api/mcp/ask` — MCP filesystem 서버의 도구로 답변 |

## 3. 파악 순서

1. **`WeatherTools`** (S6) — `@Tool(description)`과 `@ToolParam`. description은 **기계가 읽는 명세**입니다. 모호하면 도구가 호출되지 않거나 잘못 호출됩니다 (S14).
2. **`OrderTools`** (S8 · S9) — "LLM을 믿지 않는다"
   - userId를 파라미터로 받지 않고, 서버가 아는 인증 주체만 사용 (권한)
   - 수령인 이름은 반환하지 않음 (반환 데이터 최소화)
   - 읽기 도구만 제공. 쓰기 도구는 사람 확인(HITL) 후 실행해야 함 (부수효과)
3. **`ToolController`** — `defaultTools(weatherTools, orderTools)`로 등록. 같은 질문을 `/ask`와 `/ask-notool`에 보내 비교합니다.
4. **`application.properties`의 `spring.ai.mcp`** (S12) → **`McpController`** (S11) — 도구 코드는 0줄. MCP 서버가 알려 준 도구 목록(`ToolCallbackProvider`)을 `@Tool`과 같은 `defaultTools(...)`로 넘깁니다. (`defaultToolCallbacks()`는 Spring AI 2.0에서 deprecated)

## 4. Part 1 — @Tool 실습

| 요청 (`GET`) | 확인할 것 |
|---|---|
| `/api/tool/ask?q=서울 날씨 어때?` | 콘솔에 `[Tool 호출] getCurrentWeather(city=서울)` 로그 → 실시간(가짜) 데이터로 답변 |
| `/api/tool/ask-notool?q=서울 날씨 어때?` | 도구가 없어 "실시간 정보를 알 수 없다"는 답변 |
| `/api/tool/ask?q=대구 날씨 어때?` | 폴백 메시지("서울, 부산, 제주만 조회 가능")를 LLM이 자연어로 전달 |
| `/api/tool/ask?q=내 최근 주문 상태 알려줘` | `getMyOrders()` 호출 → ORD-5501, ORD-5588 |
| `/api/tool/ask?q=ORD-7701 주문 상태 알려줘` | 다른 사용자의 주문 → **조회 불가** (권한 검증) |
| `/api/tool/ask?q=` | 400 Bad Request (LLM 호출 없음) |

브라우저에서는 한글을 그대로 입력해도 됩니다. curl은 URL 인코딩이 필요합니다.
```powershell
curl "http://localhost:8080/api/tool/ask?q=%EC%84%9C%EC%9A%B8%20%EB%82%A0%EC%94%A8%20%EC%96%B4%EB%95%8C%3F"
```

## 5. Part 2 — MCP 실습 (S11 · S12)

MCP는 **기본값이 꺼져 있습니다.** 켜지 않으면 chap01~07 실습에 영향이 없습니다.

1. **Node.js 설치 확인** — `npx`로 MCP 서버(`@modelcontextprotocol/server-filesystem`)를 실행합니다.
   ```powershell
   node -v
   ```
2. **환경 변수로 MCP 켜기**
   ```powershell
   $env:MCP_ENABLED="true"
   .\mvnw.cmd spring-boot:run
   ```
   IntelliJ는 Run Configuration > Environment variables에 `MCP_ENABLED=true`를 추가합니다.
3. **요청**
   | 요청 (`GET`) | 확인할 것 |
   |---|---|
   | `/api/mcp/ask?q=mcp-docs 폴더에 어떤 파일이 있어?` | `meeting-notes.md` 목록 |
   | `/api/mcp/ask?q=회의록에서 다음 배포일을 알려줘` | 파일을 읽어 "12월 18일" 답변 |

   DEBUG 로그 `[MCP 도구] read_file - ...`로 서버가 알려 준 도구 목록을 볼 수 있습니다.

   **비교 실험 (S14):** `McpController`의 `.defaultSystem(SYSTEM_PROMPT)` 줄을 주석 처리하고 같은 질문을 보내 보세요.
   LLM이 도구를 부르지 않고 "회의록 파일 경로를 알려 주세요"라고 되묻습니다.
   도구가 연결돼 있어도, **언제·어떤 순서로 쓸지 알려 주지 않으면 호출되지 않습니다.**

**설정 포인트 (`application.properties`)**
- Windows의 `npx`는 배치 파일이라 Java가 직접 실행하지 못합니다. 그래서 `command=cmd.exe` + `args[0]=/c`, `args[1]=npx`로 감쌌습니다. macOS/Linux는 `command=npx`로 바꾸고 `/c`, `npx` 두 줄을 지운 뒤 나머지 `args`를 `[0]`부터 다시 번호를 매깁니다.
- MCP 서버가 접근할 수 있는 폴더는 **프로젝트 루트의 `mcp-docs/`뿐**입니다. 다른 폴더는 환경 변수 `MCP_FS_PATH`로 지정하되, 폴더가 반드시 있어야 합니다.
- filesystem 서버는 **쓰기 도구(`write_file` 등)도 노출합니다.** 실습 원본 폴더를 연결하지 마세요 (S9 부수효과).

## 6. @Tool vs MCP — 무엇을 택할까 (S13)

| 판단 축 | @Tool 직접 구현 | MCP 서버로 노출 |
|---|---|---|
| 소비자 수 | 우리 앱 하나 | 여러 AI 앱·팀 |
| 변경 빈도 | 거의 안 바뀜 | 자주 추가·변경 |
| 조직 경계 | 같은 코드베이스 | 팀·시스템 경계를 넘음 |
| 운영 부담 | 없음 | 서버 배포·인증·모니터링 |

**실무 순서:** `@Tool`로 만들어 검증 → 여러 곳에서 쓰이게 되면 MCP 서버로 승격.

## 7. 주의 사항 (S9)

- **권한:** Tool 안에서 인증 주체 기준으로 검증합니다. 데모는 `demo.current-user`로 대신하지만, 실무에서는 `SecurityContextHolder`를 씁니다.
- **비용·루프:** 도구 호출이 반복되면 토큰과 API 비용이 늘어납니다. 실무에서는 최대 호출 횟수와 타임아웃을 제한하세요. (이 데모에는 구현되어 있지 않습니다.)
- **인젝션:** 입력이나 문서에 숨은 지시로 도구 오남용을 유도할 수 있습니다. chap03의 방어 기법과 도구별 입력 검증을 함께 씁니다.
- **데이터는 가짜입니다.** 날씨와 주문은 고정 데이터이며, 외부 API나 DB를 호출하지 않습니다.
