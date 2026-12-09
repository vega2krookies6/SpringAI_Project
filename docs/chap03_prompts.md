# chap03_prompts 소스 빠르게 파악하기

> 대응 강의 슬라이드: S03_Prompt_Engineering
> 소스 위치: `src/main/java/dev/first/myspringai/chap03_prompts`
> 모든 엔드포인트는 GET이며 기본 경로는 `/api/s03`입니다. (각 컨트롤러 메서드 주석에 테스트 URL 기재)

<!-- prereq:start -->
## 준비물

**의존성 (`pom.xml`)** — chap01과 같습니다. 추가 의존성 없음.

| artifactId | 용도 |
|---|---|
| `spring-boot-starter-webmvc` | REST API (`@RestController`) |
| `spring-ai-starter-model-openai` | `ChatClient` · `ChatModel` 등 OpenAI 연동 (버전은 `spring-ai-bom` 2.0.3이 관리) |

**파일 · 디렉토리** — 프롬프트 템플릿(`.st`, StringTemplate 문법)

| 경로 | 사용하는 클래스 |
|---|---|
| `src/main/resources/prompts/system.st` | `PromptFileController` · `PromptFileService` (S9 외부 파일 프롬프트) |
| `src/main/resources/prompts/few-shot-sentiment.st` | `FewShotService` (Few-shot 예시) |
| `src/main/resources/prompts/system-customer-center.st` | `PromptQualityService` (프롬프트 품질 Before/After) |
| `src/main/resources/prompts/system-hardened-refund-bot.st` | `PromptInjectionService` (인젝션 방어 프롬프트) |
| `src/main/resources/application.properties` | `spring.ai.openai.chat.temperature=0.3` (비교 실험 재현성) |

- `.st` 파일은 `@Value("classpath:/prompts/...")`로 주입됩니다. 파일 이름을 바꾸면 해당 클래스의 경로도 함께 바꿔야 합니다.

**외부 준비**: 환경 변수 `OPENAI_API_KEY`

> ⚠️ 현재 `pom.xml`에는 chap05의 pgvector 의존성이 들어 있어, **이 장을 실행할 때도 Docker Desktop이 켜져 있어야 앱이 시작됩니다.** DB 없이 실습하려면 `git checkout chap04-done`으로 chap04 시점 소스를 쓰세요.
<!-- prereq:end -->

## 1. 파악 순서

Controller와 Service는 **이름이 같은 1:1 짝**입니다. (`XxxController` → `XxxService`)
먼저 `SimpleBeforeAfterController`로 구조를 이해하고, 공통 유틸 `PromptRunner`를 본 뒤
슬라이드 순서대로 짝을 하나씩 봅니다.

| 순서 | 슬라이드 | 컨트롤러 → 서비스 | 핵심 | URL |
|---|---|---|---|---|
| 입문 | S5·S6 | `SimpleBeforeAfterController` (Service 없음) | PromptRunner 없이 ChatClient만으로 Before/After 비교 | `/api/s03/simple/*` |
| 0 | 공통 | `PromptRunner`, `dto/BeforeAfterResponse` | 호출 유틸과 Before/After 비교 응답 형식 | — |
| 1 | S5~S7 | `PromptQualityController` → `PromptQualityService` | 역할·형식·제약, system/user 분리, 4요소 | `/api/s03/quality`, `/role`, `/system-prompt` |
| 2 | S8 | `PromptTemplateController` → `PromptTemplateService` | `PromptTemplate` 변수 바인딩 | `/api/s03/template/travel*` |
| 3 | S9 | `PromptFileController` → `PromptFileService` | `.st` 외부 파일 관리 | `/api/s03/template/prompt-file`, `/chat*` |
| 4 | S10·S11 | `FewShotController` → `FewShotService` | Zero-shot vs Few-shot | `/api/s03/technique/zero-shot`, `/few-shot`, `/shot/compare` |
| 5 | S12 | `ChainOfThoughtController` → `ChainOfThoughtService` | Chain-of-Thought | `/api/s03/technique/cot/compare` |
| 6 | S13 | `CheatsheetController` (Service 없음) | 기법 선택 치트시트 | `/api/s03/technique/cheatsheet` |
| 7 | S14·S15 | `PromptInjectionController` → `PromptInjectionService` | 3중 방어(입력 검증 → 시스템 프롬프트 → 출력 검증) | `/api/s03/injection/*` |
| 8 | S16 | `KoreanPromptController` → `KoreanPromptService` | 한국어 전략 | `/api/s03/korean/*` |
| 9 | S17 | `PromptLabController` → `PromptLabService` | V1~V4 실습 | `/api/s03/lab/prompt-versions` |

## 2. 빠르게 보는 요령

1. **`PromptRunner`만 정확히 이해하면 됩니다.**
   서비스 대부분은 프롬프트 문자열을 만들어 `runner.user()`나 `runner.systemAndUser()`에 넘기는 게 전부입니다.
   실제 차이는 코드가 아니라 **프롬프트 문장**에 있습니다.

2. **대부분의 비교 실습이 `BeforeAfterResponse`를 반환합니다.**
   서비스 코드에서는 before 프롬프트와 after 프롬프트가 어떻게 다른지만 보면 됩니다.
   응답에 토큰 수(`beforeTokens` / `afterTokens`)도 함께 나오므로 품질과 비용을 같이 비교할 수 있습니다.

3. **`src/main/resources/prompts/*.st` 파일도 같이 엽니다.**
   다음 서비스는 프롬프트를 코드가 아니라 이 폴더의 파일에서 읽어 옵니다.

   | 파일 | 사용하는 서비스 | 바인딩 변수 |
   |---|---|---|
   | `system.st` | `PromptFileService` | `{service}` |
   | `system-customer-center.st` | `PromptQualityService` | `{company}` |
   | `few-shot-sentiment.st` | `FewShotService` | `{review}` |
   | `system-hardened-refund-bot.st` | `PromptInjectionService` | 없음 (원문 그대로 사용) |

4. **코드를 읽기 전에 URL을 먼저 호출해 봅니다.**
   결과 JSON에 프롬프트 원문과 응답이 함께 나오므로, 결과를 본 뒤 코드를 읽으면 훨씬 빨리 이해됩니다.

5. **`/api/s03/template/chat/raw`와 `/api/s03/template/chat`을 함께 비교해 보세요.**
   - `/chat/raw` : `Resource`를 `system()`에 그대로 넘김 → `.st` 파일 안의 `{service}`가 **치환되지 않은 채** 전달
   - `/chat`     : `PromptTemplate`으로 `{service}`를 바인딩한 뒤 전달
   이번 장에서 가장 흔히 빠지는 함정입니다.

## 3. 호출 비용 주의

- `/api/s03/lab/prompt-versions`는 기본 설정(`runs=3`)으로 부르면 LLM을 **12번** 호출합니다.
  먼저 `?runs=1`(4번 호출)로 동작을 확인하세요. 최대값은 서비스에서 3으로 제한됩니다.
- 비교형 엔드포인트(`BeforeAfterResponse` 반환)는 한 번 호출에 LLM을 2번 부릅니다.
- `/api/s03/injection/defense`는 방어 없는 봇과 방어된 봇을 모두 호출합니다.
  단, 1차 입력 검증에서 차단되면 방어된 봇은 호출하지 않습니다.
- `/api/s03/technique/cheatsheet`, `/api/s03/template/prompt-file`은 LLM을 호출하지 않습니다.
- 실습 재현성을 위해 `application.properties`에서 temperature를 0.3으로 고정해 두었습니다.
