# chap06_rag_evaluation — RAG 튜닝과 평가

> 대응 강의 슬라이드: S06_RAG품질개선_튜닝과평가
> 소스 위치: `src/main/java/dev/first/myspringai/chap06_rag_evaluation`
> 실습 문서: `src/main/resources/docs/company-policy.txt` (가상의 사내 인사규정)
> 평가 세트: `src/main/resources/eval/evaluation-set.json` (15문항)
> 목표: **측정 없이는 개선 없다.** 평가 세트로 현재 품질을 숫자로 재고, 튜닝 1가지를 적용한 뒤 다시 재서 Before/After를 비교한다.

<!-- prereq:start -->
## 준비물

**의존성 (`pom.xml`)** — chap05와 같습니다. 추가 의존성 없음.

- 계약서 PDF 적재(튜닝 실습용)에 `spring-ai-pdf-document-reader`를 사용합니다.

- `RelevancyEvaluator` · `EvaluationRequest`(LLM-as-a-Judge)는 `spring-ai-starter-model-openai`가 함께 가져옵니다.
- 평가 세트 JSON은 Spring Boot 4 기본 Jackson 3(`tools.jackson.databind.json.JsonMapper`)으로 읽습니다 (`spring-boot-starter-webmvc`에 포함).
- pgvector 관련 의존성(`spring-ai-starter-vector-store-pgvector`, `spring-boot-docker-compose`)이 필요합니다.

**파일 · 디렉토리**

| 경로 | 용도 |
|---|---|
| `docker-compose.yml` (프로젝트 루트) | pgvector 컨테이너 (chap05와 공용) |
| `src/main/resources/docs/company-policy.txt` | 튜닝 · 평가 공용 문서 (`category=인사규정`) |
| `src/main/resources/docs/sample-contract.pdf` | 튜닝 실습 전용 문서 (`category=계약서`, 평가에서는 제외) |
| `src/main/resources/eval/evaluation-set.json` | 평가 세트 15문항 (`EvaluationService`) |
| `src/main/resources/application.properties` | `rag.chunk-sizes`, `rag.active-chunk-size`, `rag.top-k`, `rag.similarity-threshold` |

- 이 장의 데이터는 `collection=tuning` + 메타데이터 `chunkSize`로 구분합니다.

**외부 준비**
- 환경 변수 `OPENAI_API_KEY`
- Docker Desktop 실행
<!-- prereq:end -->

## 1. 실행 전 준비

- **chap05와 같은 환경을 씁니다.** Docker Desktop이 켜져 있어야 하며, 앱을 실행하면 pgvector 컨테이너가 자동으로 뜹니다. ([chap05_rag_pipeline.md](chap05_rag_pipeline.md) 1장 참고)
- **chap05와 같은 `vector_store` 테이블을 씁니다.** chap06의 모든 청크에는 `collection = "tuning"` 메타데이터가 붙어 chap05(`rag-pipeline`) 데이터와 섞이지 않습니다.
- chap05의 적재를 하지 않았어도 chap06은 독립적으로 실습할 수 있습니다.

## 2. 클래스 구성

### 전체 흐름

```text
[사전] POST /api/tuning/ingest-all
   TuningController → TuningService : 인사규정(txt) + 계약서(PDF)를 청크 크기 200/500/1000으로 각각 적재
                                      (metadata: chunkSize · source · category)

[튜닝 — 눈으로 비교] GET /api/tuning/compare · /api/tuning/search
   TuningController → TuningService
      compare : 같은 질문을 청크 크기 200/500/1000별로 검색 → 크기별 근거 비교
      search  : topK · threshold · category를 바꿔 가며 검색 → 근거 개수 · 점수 비교 (LLM 호출 없음)

[평가 — 숫자로 측정] POST /api/eval/run  (evaluation-set.json 15문항)
   EvalController → EvaluationService.run()  (채점관)
      문항마다 반복:
      ① 답변     : RagAnswerService.ask(질문)  (수험생)
                   검색(topK · threshold · active-chunk-size, 인사규정만) → 근거 0건이면 LLM 호출 없이 "확인할 수 없습니다"
                   → RagAnswer(답변 · 근거 · 근거 토큰)
      ② 채점     : trap        → "확인할 수 없습니다"라고 하면 PASS
                   답 못함     → FAIL (근거 적중 여부로 검색 실패 / 생성 실패 구분)
                   뭔가 답함   → RelevancyEvaluator(LLM 심판) YES/NO
   → Report(통과율 · 유형별 통과율 · 근거 적중률 · 평균 근거 토큰 · failedIds) 반환

[단건 확인] GET /api/eval/ask?q=...  → RagAnswerService.ask() 결과만 반환 (채점 없음)
```

> 핵심: **튜닝(TuningService)은 검색 결과를 눈으로 비교**, **평가(EvaluationService)는 답변까지 만들어 숫자로 채점**한다.
> 설정 하나 변경 → 재시작 → `/run` → Before/After 리포트 비교가 chap06의 실습 사이클이다.

### 클래스 목록

| 패키지 | 클래스 | 슬라이드 | 역할 |
|---|---|---|---|
| `controller` | `TuningController` | S6·S7 | `/api/tuning/*` — 청크 크기별 적재·비교, 검색 파라미터 실험 |
| `controller` | `EvalController` | S10~S12·S14 | `/api/eval/*` — 질의응답, 평가 세트 실행 |
| `tuning` | `TuningService` | S6·S7 | 인사규정(txt) + 계약서(pdf)를 200/500/1000 토큰으로 각각 적재 (`chunkSize` · `category` 메타데이터로 구분) |
| `eval` | `RagAnswerService` | S10·S11 | 평가 대상 RAG. **사용한 근거 문서를 함께 반환** |
| `eval` | `EvaluationService` | S5·S10~S12 | 평가 세트 실행 → 통과율·근거 적중률·토큰 리포트 |
| `eval` | `EvaluationSet` | S12 | `evaluation-set.json` 매핑 모델 |

### 2-1. TuningService와 EvaluationService의 차이

| | `TuningService` | `EvaluationService` |
|---|---|---|
| 묻는 질문 | 검색이 어떻게 되는가? | 그래서 답변이 좋아졌는가? |
| 하는 일 | 적재, 청크 크기별 검색 비교, topK·threshold 실험 | 15문항을 실제 RAG로 답하게 하고 채점 |
| 대상 단계 | **검색(Retrieval)**만 | **검색 + 생성(Generation)** 전체 |
| 대상 문서 | 인사규정(txt) + 계약서(pdf) | 인사규정(txt)만 (평가 세트 기준) |
| LLM 호출 | 없음 (임베딩만) | 답변 15회 + 심판 최대 12회 |
| 결과물 | 문서 조각과 score (사람이 눈으로 판단) | 통과율 · 근거 적중률 · 토큰 (숫자 리포트) |
| 설정값 | URL 파라미터로 즉석에서 바꿈 | `application.properties` 값 사용 (재시작 필요) |
| 비유 | **실험실**: 값을 바꿔 보며 감을 잡음 | **시험**: 정한 값을 객관적으로 채점 |

**흐름**: `TuningService`로 후보 값을 찾고, 그 값을 `application.properties`에 반영한 뒤, `EvaluationService`로 Before/After 점수를 비교합니다.

> 계약서 PDF는 **튜닝 실습 전용**입니다. 청크 잘림과 `category` 필터 효과를 보는 비교 재료로만 씁니다.
> `RagAnswerService`는 `source=company-policy.txt` 필터로 인사규정만 검색합니다. 평가 대상 문서가 바뀌면 Before/After 비교의 기준이 흔들리기 때문입니다.

## 3. 파악 순서

1. **`TuningService.ingestAll()`** (S6)
   - 같은 문서를 청크 크기마다 따로 적재합니다. `chunkSize` 메타데이터를 다르게 붙여 한 테이블 안에 "논리적 컬렉션"을 만듭니다.
2. **`TuningService.compare()` · `search()`** (S6·S7)
   - 필터로 청크 크기를 골라 검색합니다. `topK` · `similarityThreshold` · `category`를 바꿔 가며 결과를 비교합니다.
3. **`RagAnswerService.ask()`** (S10·S11)
   - chap05는 `QuestionAnswerAdvisor`를 썼지만, 여기서는 **직접 검색**합니다. 평가(`EvaluationRequest`)에 "그때 사용된 근거 문서"가 필요하기 때문입니다.
4. **`evaluation-set.json` → `EvaluationSet`** (S12)
   - 일반 9 · 경계 3 · 함정 3. 문항마다 기대 근거(`expectedSource`, 예: `제12조`)와 답변 가능 여부(`answerable`)가 있습니다.
5. **`EvaluationService.run()`** (S5·S10)
   - 문항별 판정 규칙은 아래 4장을 참고합니다.

## 4. 평가 판정 규칙 (`EvaluationService`)

| 문항 | 조건 | 판정 | note |
|---|---|---|---|
| 함정 (`answerable: false`) | 답변에 "확인할 수 없습니다" 포함 | PASS | 환각 억제 성공 |
| 함정 | 그 외 | FAIL | 근거 없이 답변함 (환각) |
| 일반·경계 | "확인할 수 없습니다"라고 답함 + 근거 적중 O | FAIL | 근거는 검색됐으나 답변 실패 (프롬프트·생성 확인) |
| 일반·경계 | "확인할 수 없습니다"라고 답함 + 근거 적중 X | FAIL | 검색 실패 (topK/threshold/청크 크기 확인) |
| 일반·경계 | 답변함 → `RelevancyEvaluator`(LLM-as-a-Judge) 판정 | PASS / FAIL | 관련성 통과 / 관련성 미달 |

**근거 적중(`evidenceHit`)**: 검색된 근거 텍스트에 기대 조항(예: `제12조`)이 들어 있는지 확인합니다.
**검색 단계**와 **생성 단계** 중 어디서 실패했는지 나누는 데 씁니다.
청크가 조항 중간에서 잘려 조항 번호가 빠지면, 실제로는 맞는 근거여도 `false`가 될 수 있습니다.

### 4-1. Spring AI가 제공하는 Evaluator 종류

> 패키지: `org.springframework.ai.chat.evaluation` (Spring AI 2.0.3)
> 공통 인터페이스: `org.springframework.ai.evaluation.Evaluator` — `evaluate(EvaluationRequest)` → `EvaluationResponse`(`isPass()`)

두 Evaluator 모두 **LLM-as-a-Judge** 방식입니다. 다른 LLM 호출에게 RAG 답변을 보여 주고 YES/NO로 판정받습니다.
차이는 **무엇을 기준으로 채점하느냐**입니다.

| | `RelevancyEvaluator` (관련성) | `FactCheckingEvaluator` (사실 검증) |
|---|---|---|
| 묻는 것 | 답변이 **질문에 맞게**, 근거와 어긋나지 않게 답했는가? | 답변 내용이 **근거 문서로 뒷받침되는가?** |
| 심판에게 주는 재료 | **질문 + 답변 + 근거** | **근거 + 답변** (질문 없음) |
| 잡아내는 문제 | 동문서답, 질문과 무관한 답 | **환각**: 근거에 없는 내용을 지어낸 답 |
| 공식 설명 | "query에 대한 response의 관련성을 context 기반으로 평가" | "claim이 document에 의해 논리적으로 뒷받침되는지 검증" (근거 기반 환각 탐지) |
| 생성 | `new RelevancyEvaluator(builder)` 또는 `RelevancyEvaluator.builder()` | `FactCheckingEvaluator.builder(builder).build()` |
| 프롬프트 교체 | `builder().promptTemplate(...)` | `builder(...).evaluationPrompt(...)` |
| chap06 사용 여부 | ✅ `EvaluationService`에서 사용 | ❌ 미사용 |

**기본 판정 프롬프트** (라이브러리 내장)

```text
[RelevancyEvaluator]
Your task is to evaluate if the response for the query
is in line with the context information provided.
You have two options to answer. Either YES or NO.
Answer YES, if the response for the query
is in line with context information otherwise NO.
Query: {query}
Response: {response}
Context: {context}
```

```text
[FactCheckingEvaluator]
Evaluate whether or not the following claim is supported by the provided document.
Respond with "yes" if the claim is supported, or "no" if it is not.
Document: {document}
Claim: {claim}
```

**차이가 드러나는 예** (질문 "연차는 며칠?", 근거 = 제12조 15일)

| 답변 | Relevancy | FactChecking | 이유 |
|---|---|---|---|
| "연차는 15일입니다." | PASS | PASS | 질문에 맞고 근거에도 있음 |
| "연차는 15일이고, **회사 헬스장도 무료입니다.**" | PASS 가능 | **FAIL** | 질문에는 답했지만, 헬스장 내용은 근거에 없음 (환각) |
| "병가는 60일입니다." (근거에 병가 조항도 있다면) | **FAIL** | PASS 가능 | 사실이긴 하지만 질문과 무관함 (동문서답) |

**chap06에 적용할 때**
- 현재 `EvaluationService`는 `RelevancyEvaluator`만 씁니다. 환각은 **trap 문항**("확인할 수 없습니다"라고 답했는가)으로만 점검합니다.
- `FactCheckingEvaluator`를 함께 쓰면 **답할 수 있는 문항에서 근거에 없는 말을 덧붙이는 환각**까지 잡을 수 있습니다. 대신 문항당 LLM 호출이 1회 늘어납니다.
- 공식 문서는 사실 검증에 **작고 효율적인 전용 모델**을 권장합니다. 예: Ollama의 Bespoke-Minicheck → `FactCheckingEvaluator.forBespokeMinicheck(builder)`
- `FactCheckingEvaluator`는 근거가 주어진 상황용입니다. 근거 없이 모델의 상식을 묻는 퀴즈(closed-book) 평가에는 맞지 않습니다.

## 5. 실습 순서 (S14 Before/After 리포트)

| STEP | 할 일 | URL / 위치 |
|---|---|---|
| 0. 적재 | 인사규정(txt) + 계약서(pdf)를 청크 크기별 3벌 적재 | `POST http://localhost:8080/api/tuning/ingest-all` |
| 1. 관찰 | 같은 질문을 청크 크기별로 비교 | `GET http://localhost:8080/api/tuning/compare?q=근속 5년차 직원의 연차는 며칠이고, 급한 일이 생겨 미리 신청하지 못하면 어떻게 하나요?&topK=1&category=인사규정` — 정답이 제12조 ②(가산)와 ④의 "다만…"(예외)에 흩어져 있어, 작은 청크는 한쪽을 놓치고 큰 청크는 무관한 조항이 섞이는 것이 보임 |
| 2. Before | 현재 설정으로 평가 → 리포트 저장 | `POST http://localhost:8080/api/eval/run` |
| 3. 튜닝 | **한 번에 한 가지만** 변경 | `application.properties`의 `rag.*` (6장 참고) |
| 4. After | **앱 재시작** 후 같은 평가 다시 실행 | `POST http://localhost:8080/api/eval/run` |
| 5. 비교 | 통과율 · 근거 적중률 · 평균 토큰 · `failedIds` 비교 | Before/After 리포트 |

```powershell
curl -X POST "http://localhost:8080/api/tuning/ingest-all"
curl -X POST "http://localhost:8080/api/eval/run" -o before.json
# application.properties 수정 → 앱 재시작
curl -X POST "http://localhost:8080/api/eval/run" -o after.json
```

그 밖의 실험용 URL은 다음과 같습니다.

| 메서드 | URL | 설명 |
|---|---|---|
| GET | `http://localhost:8080/api/tuning/search?q=병가를 쓰면 월급은 얼마나 나오나요?&chunkSize=500&category=인사규정&topK=5&threshold=0.25` | 0.0일 때(4건)보다 노이즈가 빠져 2건이 되는지 (0.4로 올리면 0건) |
| GET | `http://localhost:8080/api/tuning/search?q=검수 결과는 며칠 이내에 통보해야 하나요?&chunkSize=500&topK=4` | 필터 없음 — 인사규정·계약서 청크가 섞여 나옴 (`hits[].category` 확인) |
| GET | `http://localhost:8080/api/tuning/search?q=검수 결과는 며칠 이내에 통보해야 하나요?&chunkSize=500&topK=4&category=계약서` | 메타데이터 필터 — 계약서 청크만 남음 |
| GET | `http://localhost:8080/api/tuning/compare?q=하자보증기간은 언제부터 얼마 동안이고, 그 기간에 발견된 하자는 어떻게 처리하나요?&topK=1&category=계약서` | PDF 계약서로 청크 크기 비교 |
| GET | `http://localhost:8080/api/eval/ask?q=연차 유급휴가는 며칠인가요?` | 현재 설정으로 질의응답 1건 |

## 6. 튜닝 대상 설정 (`application.properties`)

```properties
# ingest-all 이 적재할 청크 크기 목록
rag.chunk-sizes=200,500,1000
# 평가·질의에 쓸 청크 크기 (chunk-sizes 중 하나여야 함)
rag.active-chunk-size=500
# 근거 개수
rag.top-k=4
# 최소 유사도 (0.0 = 제한 없음)
rag.similarity-threshold=0.0
```

| 바꿀 값 | 기대 효과 (S6·S7) | 주의 |
|---|---|---|
| `active-chunk-size` 500 → 200 | 정밀 매칭 ↑, 평균 토큰 ↓ | 조항이 잘려 예외 조항 누락 위험 |
| `active-chunk-size` 500 → 1000 | 문맥 보존 ↑ | 노이즈 ↑, 평균 토큰 ↑ |
| `top-k` 4 → 2 | 노이즈 ↓, 토큰 ↓ | 정답 근거를 놓칠 수 있음 (근거 적중률 확인) |
| `similarity-threshold` 0.0 → 0.25 | 무관한 근거 차단, 함정 문항 통과율 ↑ | 너무 높으면 일반 문항이 "검색 실패" |

**값은 앱이 시작될 때 읽습니다.** 바꾼 뒤에는 반드시 앱을 재시작하세요.
청크 크기만 바꿀 때는 다시 적재할 필요가 없습니다. 200/500/1000이 이미 모두 적재되어 있습니다.

### 6-1. 속성별 상세 설명

세 속성은 역할이 나뉩니다.

| 속성 | 읽는 곳 | 쓰이는 시점 | 역할 |
|---|---|---|---|
| `rag.chunk-sizes` | `TuningService` | **적재** (`/api/tuning/ingest-all`) | 실험할 청크 크기 **후보 목록** |
| `rag.active-chunk-size` | `RagAnswerService` | **검색·평가** (`/api/eval/...`) | 후보 중 **지금 쓸 하나** |
| `rag.similarity-threshold` | `RagAnswerService` | **검색** | 이 점수 미만 근거는 **버리는 기준선** |

#### ① `rag.chunk-sizes=200,500,1000` — 청크 크기 후보 목록

- 쉼표로 구분한 **토큰 수** 목록입니다. 글자 수가 아닙니다. `TokenTextSplitter.withChunkSize(size)`에 그대로 들어갑니다.
- `ingest-all`을 호출하면 같은 문서(`company-policy.txt`)를 **크기마다 한 번씩, 총 3벌** 잘라 적재합니다.
- 각 청크의 메타데이터에 `chunkSize="200"` 같은 값이 붙습니다. 그래서 한 테이블 안에서도 크기별로 골라 검색할 수 있습니다.

  ```text
  vector_store 테이블
   ├─ chunkSize=200  → 잘게 자른 청크 N개
   ├─ chunkSize=500  → 중간 크기 청크 M개
   └─ chunkSize=1000 → 크게 자른 청크 K개
  ```

- `/api/tuning/compare`는 이 목록을 돌면서 **같은 질문으로 크기별 검색 결과를 나란히** 보여 줍니다.
- 후보를 바꾸면(예: `300,800` 추가) 재시작한 뒤 `ingest-all`을 **다시 호출**해야 합니다.

| 크기 | 장점 | 단점 |
|---|---|---|
| 작게 (200) | 질문과 딱 맞는 부분만 검색, 근거 토큰 ↓ | 조항이 중간에 잘려 "단, ~는 예외" 같은 문맥을 놓침 |
| 중간 (500) | 조항 1~2개 단위 — 대부분 문서의 출발점 | — |
| 크게 (1000) | 문맥 보존 | 관련 없는 내용이 섞여 노이즈 ↑, 토큰 비용 ↑ |

#### ② `rag.active-chunk-size=500` — 지금 운영에 쓰는 크기 (기준선)

- 평가(`/api/eval/run`)와 질의는 **이 크기의 청크만** 필터로 골라 검색합니다.

  ```java
  // RagAnswerService.ask()
  b.eq(TuningService.CHUNK_SIZE_KEY, String.valueOf(activeChunkSize))
  ```

- Before/After 실험에서 이 값이 **"Before" 기준선**입니다. 500으로 리포트를 한 번 뽑고, 200이나 1000으로 바꿔 재시작한 뒤 다시 뽑아 비교합니다.
- ⚠️ 반드시 `chunk-sizes` 목록 **안의 값**이어야 합니다. 목록에 없는 값(예: 300)을 넣으면 필터에 걸리는 청크가 0개가 되어 모든 문항이 "검색 실패"로 나옵니다.

#### ③ `rag.similarity-threshold=0.0` — 최소 유사도 기준선

- `SearchRequest.similarityThreshold(threshold)`로 전달됩니다. 유사도 점수(0~1, 클수록 비슷함)가 이 값보다 **낮은 청크는 topK 안에 들어도 버립니다**.
- **0.0 = 필터 없음**: 아무리 무관해도 상위 topK개는 항상 근거로 들어갑니다. 실험의 출발점으로 일부러 0.0을 둡니다.
- 근거가 하나도 남지 않으면 LLM을 부르지 않고 `NOT_FOUND_ANSWER`를 바로 반환합니다. 환각을 막고 토큰도 아낍니다.

| 값 | 결과 |
|---|---|
| 0.0 | 함정 문항(문서에 없는 질문)에도 엉뚱한 근거가 붙어 **그럴듯한 환각**이 나올 수 있음 |
| 적당히 (실측 예: 0.25) | 무관한 근거는 걸러지고 정상 문항은 통과 |
| 너무 높게 (실측 예: 0.4) | 정답 근거까지 버려져 정상 문항도 "검색 실패" |

> 💡 **적정값은 데이터마다 다릅니다** (chap04 데모의 "캘리브레이션"). `/api/tuning/compare`나 `/api/rag/search` 응답의 `score`를 보고 정답 근거가 몇 점, 무관한 근거가 몇 점인지 확인한 뒤 **그 사이**로 정하세요.

#### 실험 순서 요약

1. `rag.chunk-sizes`에 후보를 정하고 `/api/tuning/ingest-all`로 한 번 적재합니다.
2. `active-chunk-size=500`, `similarity-threshold=0.0`으로 `/api/eval/run` → **Before** 리포트를 받습니다.
3. 값 **하나만** 바꾸고 재시작한 뒤 다시 `/api/eval/run` → **After** 리포트를 받습니다.
4. 정답률, 함정 문항 통과율, 평균 근거 토큰을 비교합니다. 한 번에 여러 값을 바꾸면 무엇 때문에 좋아졌는지 알 수 없습니다.

## 7. 리포트 읽는 법 (`/api/eval/run` 응답)

| 필드 | 의미 |
|---|---|
| `overallPassRate` | 전체 통과율 (예: `12/15 (80%)`) |
| `passRateByType` | 일반 · 경계 · 함정별 통과율 |
| `evidenceHitRate` | 기대 근거가 있는 문항 중 근거가 검색된 비율 → **검색 품질** |
| `avgContextTokensApprox` | 문항당 평균 근거 토큰 (근사치, 한국어 2글자 ≈ 1토큰) → **비용** |
| `failedIds` | 실패한 문항 ID — Before/After를 비교해 **회귀**(새로 깨진 문항)를 찾는다 |
| `items` | 문항별 상세 (`pass`, `note`, `evidenceHit`, `answerPreview`) |

**전체 통과율이 올라도 개별 문항이 깨질 수 있습니다** (S5 회귀).
After의 `failedIds`에 Before에는 없던 ID가 있는지 반드시 확인하세요.

## 8. 트러블슈팅

| 증상 | 원인 | 해결 |
|---|---|---|
| 모든 문항이 "검색 실패" | 적재를 안 했거나 `active-chunk-size`가 적재되지 않은 크기 | `/api/tuning/ingest-all` 호출, `active-chunk-size`가 `chunk-sizes`에 있는지 확인 |
| 함정 문항이 계속 FAIL | 근거가 없어도 그럴듯하게 답함 (환각) | `similarity-threshold`를 올려 무관한 근거 차단 |
| 같은 설정인데 결과가 조금씩 다름 | LLM 답변·판정의 무작위성 | `temperature` 고정(0.3), 여러 번 실행해 경향으로 판단 |
| `evidenceHit`가 false인데 답은 맞음 | 청크 경계에서 조항 번호가 잘림 | 청크 크기를 키우거나 `items`의 답변을 직접 확인 |

### 8-1. DB에서 적재 데이터 직접 확인하기 (pgvector 컨테이너)

collection은 별도 테이블이 아니라 `vector_store` 테이블의 **`metadata`(JSON) 컬럼 안의 값**입니다.
그래서 컨테이너에 들어간 뒤 `psql`로 DB에 접속해 SQL로 확인합니다.

#### ① 컨테이너에 들어가 DB 접속

```bash
docker exec -it rag-pgvector /bin/bash
psql -U rag -d ragdb
```

한 번에 접속할 수도 있습니다.

```bash
docker exec -it rag-pgvector psql -U rag -d ragdb
```

#### ② 확인용 SQL (읽기 전용)

```sql
-- collection별 청크 개수
SELECT metadata->>'collection' AS collection, COUNT(*)
FROM vector_store
GROUP BY 1;

-- chap06: 청크 크기 · 출처별 개수
SELECT metadata->>'chunkSize' AS size, metadata->>'source' AS source, COUNT(*)
FROM vector_store
WHERE metadata->>'collection' = 'tuning'
GROUP BY 1, 2 ORDER BY 1, 2;

-- chap07: 청크 내용 미리보기
SELECT LEFT(content, 60) AS preview
FROM vector_store
WHERE metadata->>'collection' = 'expert';
```

- `\d vector_store` — 테이블 구조 (id, content, metadata, embedding)
- `\q` — psql 종료, `exit` — 컨테이너에서 나가기
- 조회만 하세요. `DELETE` · `UPDATE`를 실행하면 적재된 데이터가 바뀝니다.

> collection 값이 **비어 있는 행**이 보이면, collection 메타데이터를 붙이기 전에 적재한 옛 데이터입니다.
> 모든 검색에 collection 필터가 있어 실습에는 영향이 없습니다.

## 9. 주의 사항

- **`/api/eval/run`은 비용이 큽니다.** 15문항 기준으로 답변 생성 15회와 관련성 판정 최대 12회, 모두 합쳐 **LLM을 최대 약 27회** 호출합니다.
- **`/api/tuning/ingest-all`은 문서를 3번 임베딩합니다.** 청크 크기 3종 각각 적재하기 때문입니다. 다시 호출하면 기존 chap06 청크를 지우고 새로 적재합니다.
- **평가 세트는 출발점입니다.** S12에 따르면 20~30문항이면 충분하고, 운영하면서 실제 질문으로 계속 보강합니다.
