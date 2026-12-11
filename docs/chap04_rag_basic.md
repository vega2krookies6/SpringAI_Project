# chap04_rag_basic 데모 실행 가이드

> 대응 강의 슬라이드: S04_RAG개념과_VectorStore기초
> 소스 위치: `src/main/java/dev/first/myspringai/chap04_rag_basic`
> 실습 문서: `src/main/resources/docs/company-policy.txt` (가상의 사내 인사규정)
> 콘솔 데모입니다. `--demo` 인자를 줄 때만 실행되며, 인자가 없으면 아무것도 하지 않습니다.

<!-- prereq:start -->
## 준비물

**의존성 (`pom.xml`)**

| artifactId | 용도 |
|---|---|
| `spring-boot-starter-webmvc` | REST API (`@RestController`) |
| `spring-ai-starter-model-openai` | `ChatClient` · `ChatModel` 등 OpenAI 연동 (버전은 `spring-ai-bom` 2.0.3이 관리) |
| `spring-ai-vector-store-advisor` | `SimpleVectorStore`(메모리 Vector Store, DB 불필요) · `QuestionAnswerAdvisor` |

- `EmbeddingModel`, `TextReader`, `TokenTextSplitter`, `Document`는 `spring-ai-starter-model-openai`가 함께 가져옵니다.

**파일 · 디렉토리**

| 경로 | 사용하는 클래스 |
|---|---|
| `src/main/resources/docs/company-policy.txt` | `ChunkingDemo` · `MiniRagDemo` (가상의 사내 인사규정) |
| `src/main/resources/application.properties` | `spring.ai.openai.embedding.options.model=text-embedding-3-small` |

**외부 준비**
- 환경 변수 `OPENAI_API_KEY`
- 실행 인자 `--demo=similarity` / `chunking` / `minirag`

> ⚠️ 현재 `pom.xml`에는 chap05의 pgvector 의존성이 들어 있어, **이 장을 실행할 때도 Docker Desktop이 켜져 있어야 앱이 시작됩니다.** DB 없이 실습하려면 `git checkout chap04-done`으로 chap04 시점 소스를 쓰세요.
<!-- prereq:end -->

## 1. 실행 순서

PPT 흐름과 같은 순서로 실행합니다. 앞의 두 데모로 RAG의 재료를 익히고, 마지막에 조립합니다.

| 순서 | 인자 | 클래스 | 슬라이드 | 확인할 것 | 비용 |
|---|---|---|---|---|---|
| 1 | `--demo=similarity` | `EmbeddingSimilarityDemo` | S10·S11 | 의미가 가까우면 벡터도 가깝다 | 임베딩 1회 (매우 적음) |
| 2 | `--demo=chunking` | `ChunkingDemo` | S12 | 청크 크기에 따른 정밀도 ↔ 문맥 보존 | **없음** (API 호출 없음) |
| 3 | `--demo=minirag` | `MiniRagDemo` | S8·S9·S16 | 적재 → 검색 → 주입 → 생성 전체 흐름 | 문서 임베딩 + 질문 임베딩 + LLM 2회 |

진입점은 `RagBasicDemoRunner`(`ApplicationRunner`)입니다. `--demo` 값에 따라 위 클래스의 `run()`을 호출합니다.

## 2. 실행 방법

0. **처음 한 번 정리** — 이름이 바뀐 클래스의 옛 `.class` 파일이 남아 있으면 Runner가 중복 등록될 수 있습니다.
   ```powershell
   .\mvnw.cmd clean compile
   ```
1. **Maven으로 실행**
   ```powershell
   .\mvnw.cmd spring-boot:run "-Dspring-boot.run.arguments=--demo=similarity"
   ```
2. **IntelliJ로 실행** — Run Configuration > **Program arguments**에 `--demo=similarity` 입력 후 실행

`--` 없이 `demo=similarity`로 주면 옵션 인자로 인식되지 않아 아무 데모도 실행되지 않습니다.

## 3. 데모별 관찰 포인트

### 1) similarity — 임베딩 유사도 (S10·S11)
- 질의 "고양이"와 5개 문장의 코사인 유사도를 막대로 출력합니다.
- **강아지 · 반려묘를 키우는 법**이 위, **자동차 · 주식 투자 전략**이 아래에 오는지 확인합니다.
- 슬라이드 예시값(0.86 / 0.79 / 0.21)과 절대값은 다를 수 있습니다. 중요한 것은 **순위와 격차**입니다.
  → S06(RAG 품질 개선)에서 `similarityThreshold`를 자기 데이터로 맞춰야 하는 이유

#### 임베딩이 의미를 아는 이유
- 임베딩 모델은 엄청난 양의 문장을 학습하면서, **비슷한 문맥에 자주 나오는 말**을 벡터 공간에서 가까운 곳에 놓습니다.
- "고양이"와 "강아지"는 "키우다, 산책, 사료, 반려" 같은 비슷한 문맥에 함께 나오니 가깝게 놓입니다.
- "주식"은 전혀 다른 문맥에 나오니 멀리 놓입니다.
- 그래서 **글자가 하나도 겹치지 않아도** 유사도가 높게 나옵니다.
  → chap06 평가 세트의 `boundary` 문항(예: "집에서 일해도" ↔ "재택근무")이 검색되는 원리도 이것입니다.

### 2) chunking — 청킹 비교 (S12)
- 같은 문서를 200 / 500 / 1000 토큰으로 나눠 청크 개수, 평균 길이, 첫 두 청크를 출력합니다.
- **작은 청크**: 조각이 정밀하지만 조항 중간에서 끊길 수 있음 (문맥 단절)
- **큰 청크**: 문맥은 온전하지만 무관한 조항이 함께 딸려옴 (노이즈)
- 정답 크기는 없습니다. 문서 성격에 따라 다르며 S06에서 '평가'로 찾습니다.

### 3) minirag — 미니 RAG (S8·S9·S16)
- `[1/3] 적재`: 원본 → 청크 개수 확인 (SimpleVectorStore, DB 불필요)
- `[2/3] 검색`: **LLM을 호출하기 전에** 근거 3개를 먼저 출력합니다. 질문(연차 휴가)과 관련된 조항이 잡혔는지 확인합니다.
- `[3/3] 생성`: RAG 적용 답변과 미적용 답변을 비교합니다.
  - 적용: 문서의 구체적 조항(일수·기한)을 인용
  - 미적용: 일반론에 그치거나 사실과 다를 수 있음 (환각)
- 검색 → 근거 주입 → 생성은 이해를 위해 직접 구현했습니다. S05에서는 이 부분이 `QuestionAnswerAdvisor` 한 줄로 바뀝니다.

## 4. 주의 사항

- **데모가 끝나도 앱은 종료되지 않습니다.**
  웹 서버가 함께 떠 있으므로 다음 데모 전에 `Ctrl+C`로 종료하세요.
  그대로 다시 실행하면 `Port 8080 was already in use` 오류가 납니다.
- **SimpleVectorStore는 메모리 저장소입니다.**
  `minirag`를 실행할 때마다 문서 전체를 다시 임베딩합니다. 재시작하면 저장 내용은 사라집니다.
- **실습 문서는 가상의 규정입니다.**
  실제 법령이나 회사 규정으로 바꿔서 실험하려면 `company-policy.txt`를 교체하세요.
