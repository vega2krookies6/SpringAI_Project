# chap02_chatmodel_advanced — 구조화 응답 · 대화 기억 · 스트리밍

> 대응 강의 슬라이드: S02_ChatModel_심화 (S9~S20)
> 소스 위치: `src/main/java/dev/first/myspringai/chap02_chatmodel_advanced`
> 목표: 실전 챗봇의 3요소 — ① 타입 안전(entity) ② 문맥 유지(ChatMemory) ③ 즉시 반응(스트리밍)을 구현한다.

<!-- prereq:start -->
## 준비물

**의존성 (`pom.xml`)**

| artifactId | 용도 |
|---|---|
| `spring-boot-starter-webmvc` | REST API (`@RestController`) |
| `spring-ai-starter-model-openai` | `ChatClient` · `ChatModel` 등 OpenAI 연동 (버전은 `spring-ai-bom` 2.0.3이 관리) |
| `lombok` (optional) | `MovieService`의 `@Slf4j`. `maven-compiler-plugin`에 annotation processor로 등록되어 있음 |

- `ChatMemory` · `MessageWindowChatMemory`(대화 기억)와 `Flux`(스트리밍, reactor-core)는 `spring-ai-starter-model-openai`가 함께 가져옵니다. 별도 추가 없음.
- IntelliJ에서는 **Settings > Build > Compiler > Annotation Processors > Enable annotation processing**을 켜야 Lombok이 동작합니다.

**파일 · 디렉토리**

| 경로 | 용도 |
|---|---|
| `src/main/resources/application.properties` | OpenAI 접속 · 모델 설정 |

**외부 준비**: 환경 변수 `OPENAI_API_KEY`

> ⚠️ 현재 `pom.xml`에는 chap05의 pgvector 의존성이 들어 있어, **이 장을 실행할 때도 Docker Desktop이 켜져 있어야 앱이 시작됩니다.** DB 없이 실습하려면 `git checkout chap04-done`으로 chap04 시점 소스를 쓰세요.
<!-- prereq:end -->

## 1. 클래스 구성

### 구조화 응답 (S9~S12)

| 클래스 | 역할 |
|---|---|
| `MovieController` | `/api/movies/*` 엔드포인트 |
| `service/MovieService` | `entity()`로 LLM 응답을 Java 타입에 매핑. JSON 함정과 대응 방법 비교 |
| `models/Movie` | 응답 구조를 정의한 record `(title, year, director)` |
| `models/ReviewAnalysis`, `models/Genre` | 리뷰 분석용 (보충 예제) |

### 대화 기억 · 스트리밍 (S13~S20)

| 클래스 | 역할 |
|---|---|
| `config/ChatConfig` | `ChatMemory`(최근 10개 메시지)와 대화 기억 Advisor가 붙은 `memoryChatClient` Bean 등록 |
| `MemoryChatController` | `/api/chat/{conversationId}` 동기 · 스트리밍 엔드포인트 |
| `service/MemoryChatService` | `@Qualifier("memoryChatClient")`로 주입받아 `conversationId`별로 대화를 분리 |

## 2. 파악 순서

1. **`Movie` → `MovieService.findMovie()`** (S10) — `.entity(Movie.class)` 한 줄로 JSON 스키마 지시 + 파싱이 자동으로 됩니다.
2. **`MovieService.findMoviesByDirector()`** (S11) — `List<Movie>`는 `ParameterizedTypeReference`로 넘깁니다 (제네릭 Type Erasure 때문).
3. **`askRawJsonTrap()` → `askRawJsonFixed()`** (S12) — 문자열로 JSON을 요청하면 ```` ```json ```` 코드펜스가 붙어 파싱이 깨질 수 있습니다.
4. **`describeFormat()`** (S9) — `entity()`가 프롬프트에 몰래 붙이는 포맷 지시문을 직접 확인합니다.
5. **`findMoviesByDirectorAdvanced()`** (보충) — 실무형 버전: 입력 검증 · 재시도 · 결과 검증 · 로그.
6. **`ChatConfig`** (S13~S15, S17) — LLM은 Stateless라서 이전 대화를 앱이 매번 다시 보내야 합니다. 이 일을 Advisor가 대신합니다.
7. **`MemoryChatController` → `MemoryChatService`** (S16·S18) — 같은 `conversationId`면 대화가 이어지고, 다르면 새 대화입니다.

## 3. 테스트 URL

### 구조화 응답

| 메서드 | URL | 슬라이드 |
|---|---|---|
| GET | `http://localhost:8080/api/movies/one?title=기생충` | S10 단건 매핑 |
| GET | `http://localhost:8080/api/movies/by-director?director=봉준호&count=3` | S11 List 매핑 |
| GET | `http://localhost:8080/api/movies/by-director/advanced?director=봉준호&count=3` | 실무형 (`count=0`이면 400) |
| GET | `http://localhost:8080/api/movies/raw-json-trap?title=기생충` | S12 함정 — 여러 번 호출해 관찰 |
| GET | `http://localhost:8080/api/movies/raw-json-fixed?title=기생충` | S12 대응① |
| GET | `http://localhost:8080/api/movies/format` | S9 포맷 지시문 (LLM 호출 없음) |
| POST | `http://localhost:8080/api/movies/review/llm` (Body: 리뷰 문장, `text/plain`) | 보충 — 리뷰 분석 |

### 대화 기억 · 스트리밍

| 메서드 | URL | 슬라이드 |
|---|---|---|
| POST | `http://localhost:8080/api/chat/kenneth` (Body: 메시지, `text/plain`) | S16 동기 대화 |
| GET | `http://localhost:8080/api/chat/kenneth/stream?message=제 이름이 뭐라고 했죠?` | S18 스트리밍 |

```powershell
curl.exe -X POST "http://localhost:8080/api/chat/kenneth" -H "Content-Type: text/plain; charset=UTF-8" -d "제 이름은 Kenneth입니다"
curl.exe -X POST "http://localhost:8080/api/chat/kenneth" -H "Content-Type: text/plain; charset=UTF-8" -d "제 이름이 뭐라고 했죠?"
curl.exe -X POST "http://localhost:8080/api/chat/guest"   -H "Content-Type: text/plain; charset=UTF-8" -d "제 이름이 뭐라고 했죠?"
curl.exe -N -G "http://localhost:8080/api/chat/kenneth/stream" --data-urlencode "message=제 이름이 뭐라고 했죠?"
```

## 4. 실습 미션 (S20)

1. 두 개의 `conversationId`(`kenneth`, `guest`)로 대화가 분리되는지 확인합니다.
2. 스트리밍 버전에서도 기억이 유지되는지 확인합니다.
3. `ChatConfig`의 `MAX_MESSAGES`를 2로 줄이고, 오래된 대화를 잊는 순간을 관찰합니다 (S17 윈도우 = 비용).

## 5. 주의 사항

- **ChatClient Bean은 `memoryChatClient` 하나뿐입니다.**
  `@Qualifier` 없이 `ChatClient`를 주입받으면 이 Bean이 들어와, 의도치 않게 대화 이력이 쌓입니다.
  기억이 필요 없는 곳(`MovieService` 등)은 `ChatClient.Builder`를 주입받아 직접 `build()`합니다.
- **대화 기억은 메모리에 저장됩니다.** 앱을 재시작하면 모든 대화가 사라집니다.
- **체감 속도는 TTFT가 좌우합니다** (S19). 총 응답 시간이 같아도 첫 토큰이 빨리 오면 빠르다고 느낍니다.
