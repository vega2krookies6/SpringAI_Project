# chap07_rag_expert — AI Expert 추천/판단 시스템

> 대응 강의 슬라이드: S07_RAG응용_추천판단시스템
> 소스 위치: `src/main/java/dev/first/myspringai/chap07_rag_expert`
> 근거 문서: `src/main/resources/docs/cloud-instances.txt` (가상의 클라우드 인스턴스 스펙·요금 자료)
> 시나리오: S7 옵션 A — 클라우드 인스턴스 추천
> 목표: "검색해서 **답하기**"를 "검색해서 **판단하기**"로 바꾼다. 판정과 근거를 한 번의 호출로 받고, 근거를 검증해 신뢰할 수 있는 판단만 자동 진행한다.

<!-- prereq:start -->
## 준비물

**의존성 (`pom.xml`)** — chap05와 같습니다. 추가 의존성 없음.

- 구조화 판정(`.entity(Recommendation.class)`)은 `spring-ai-starter-model-openai`, 검색은 `spring-ai-starter-vector-store-pgvector`를 씁니다.

**파일 · 디렉토리**

| 경로 | 용도 |
|---|---|
| `docker-compose.yml` (프로젝트 루트) | pgvector 컨테이너 (chap05와 공용) |
| `src/main/resources/docs/cloud-instances.txt` | 근거 문서 (`ExpertIngestionService`, 가상의 인스턴스 스펙·요금) |
| `src/main/resources/application.properties` | `expert.top-k`, `expert.auto-approve-score`, `expert.review-required-score` |

- 이 장의 데이터는 `collection=expert`로 구분합니다.

**외부 준비**
- 환경 변수 `OPENAI_API_KEY`
- Docker Desktop 실행
<!-- prereq:end -->

## 1. Q&A와 무엇이 다른가 (S5)

| 구분 | Q&A (chap05·06) | 판단 (chap07) |
|---|---|---|
| 질문 | "연차는 며칠인가요?" | "vCPU 4 · 메모리 8GB · 월 100 USD에 맞는 인스턴스는?" |
| 출력 | 자연어 답변 | **구조화된 판정** (decision · score · reason · evidences) |
| 사용자 | 사람 | 사람 + **다른 시스템** |
| 바뀌는 것 | — | **프롬프트(무엇을 시키나)와 출력 형식(구조화)뿐.** 검색 파이프라인은 그대로 재사용 |

## 2. 클래스 구성

### 전체 흐름

```text
[사전] POST /api/expert/ingest
   ExpertController → ExpertIngestionService : cloud-instances.txt 청킹 · 임베딩 · 적재

[본처리] POST /api/expert/recommend  (Requirement: vCPU · 메모리 · 예산 · 용도)
   ExpertController → RecommendationService.recommend()
      ① 검색        : 요구사항 → 질의문 → topK=6 검색 (chap07 collection만)
      ② 판정        : [요구사항]+[근거] → LLM → Recommendation(decision · score · reason · Evidence[])
      ③ 검증        : EvidenceVerifier — 인용문이 원문에 실제로 있는가? (실패 시 score ≤ 49)
      ④ HITL 라우팅 : score 80↑ AUTO_APPROVE / 50~79 REVIEW_REQUIRED / 50 미만 HOLD
   → ExpertResponse(판정 + 검증 결과 + routing) 반환
```

> 핵심: chap06 Q&A와 달리 **답변이 아니라 판정(점수) + 검증 + 사람에게 넘길지 결정**까지 한다.

### 클래스 목록

| 패키지 | 클래스 | 슬라이드 | 역할 |
|---|---|---|---|
| `controller` | `ExpertController` | S10 | `/api/expert/*`, 입력 검증 |
| `service` | `ExpertIngestionService` | S10 STEP 1 | 문서를 빈 줄 기준 블록으로 적재 (`collection = "expert"`) |
| `service` | `RecommendationService` | S5·S8·S10 | 검색 → 구조화 판정 → 근거 검증 → HITL 라우팅 |
| `service` | `EvidenceVerifier` | S10 STEP 3 | LLM이 낸 인용문·출처가 실제 검색 문서에 있는지 확인 |
| `dto` | `Requirement` | S7 | 입력: vcpu · memGb · budget · workload |
| `dto` | `Recommendation` · `Evidence` | S6 | LLM 판정 레코드 (`entity()` 매핑 대상) |
| `dto` | `ExpertResponse` | S10 | API 응답: 판정 + 검증 결과 + 라우팅 |

## 3. 파악 순서

1. **`Recommendation` · `Evidence`** (S6) — 필드마다 쓰는 쪽이 다릅니다.
   - `decision` · `score` → 시스템 (자동화 연결)
   - `reason` → 사람 (설명)
   - `evidences` → 감사·검증 (추적성 — 없으면 신뢰 불가)
2. **`ExpertIngestionService.ingest()`** — 토큰 수가 아니라 **문서 구조(빈 줄)** 로 나눕니다.
   인스턴스 하나의 스펙·요금·용도가 한 청크에 온전히 담기고, "■ 범용 인스턴스" 같은 제목은 각 블록 앞에 붙습니다.
3. **`RecommendationService.recommend()`** (S8)
   - ① 요구사항을 검색 질의로 만들어 검색 (`collection = "expert"`만)
   - ② 근거를 `[출처: ...]`와 함께 프롬프트에 넣고 `.entity(Recommendation.class)`로 받음
   - ③ `EvidenceVerifier`로 근거 검증
   - ④ score로 HITL 라우팅
4. **`EvidenceVerifier.verify()`** (S10 STEP 3)
   - 인용문 **전체**가 검색 문서 원문에 그대로 있는지 확인 (공백 차이만 무시)
   - `source`가 실제 검색된 문서의 출처인지 확인
   - 하나라도 틀리면 `evidenceVerified = false`가 되고, score를 보류 구간으로 낮춥니다.

## 4. HITL 라우팅 (S10)

**HITL = Human-In-The-Loop** — 판단 과정에 **사람을 끼워 넣는다**는 뜻입니다.
HITL 라우팅은 AI 판정 결과를 **신뢰도(score)에 따라 자동 처리할지, 사람에게 넘길지** 나누는 단계입니다.

- 핵심: AI가 모든 결정을 내리지 않게 합니다. **확실한 것만 자동**, 애매한 것은 **사람에게**.
- 구현: `RecommendationService.route()` — score 구간으로 3가지 값 중 하나를 반환합니다.
- 안전장치: LLM이 인용한 근거가 원문에 없으면(근거 검증 실패) score가 높아도 **49 이하로 강제 하향** → `HOLD`.
  지어낸 근거로는 자동 승인되지 않습니다.

```text
판정(score) ──▶ 근거 검증 ──실패──▶ score를 49 이하로 하향
                    │
                    ▼
            route(score)
              ├─ 80 이상  → AUTO_APPROVE     (자동 진행)
              ├─ 50 ~ 79 → REVIEW_REQUIRED  (담당자 검토 큐)
              └─ 50 미만  → HOLD             (판단 보류)
```

| score | routing | 의미 |
|---|---|---|
| 80 이상 | `AUTO_APPROVE` | 자동 진행 |
| 50 ~ 79 | `REVIEW_REQUIRED` | 담당자 검토 큐 |
| 50 미만 | `HOLD` | 판단 보류 |
| 근거 검증 실패 | `HOLD` (score를 49 이하로 하향) | 근거를 믿을 수 없으면 자동 진행 금지 |
| 검색 0건 · 응답 파싱 실패 | `HOLD` (decision = "판단 보류") | 억지 판단보다 보류가 안전 |

임계값은 `application.properties`에서 조정합니다.
```properties
# 판단에는 비교 대상이 여러 개 필요 (Q&A보다 많이)
expert.top-k=6
# 이상이면 자동 진행
expert.auto-approve-score=80
# 미만이면 판단 보류
expert.review-required-score=50
```

## 5. 실습 순서 (S10)

| STEP | 메서드 | URL | 확인할 것 |
|---|---|---|---|
| 1. 적재 | POST | `http://localhost:8080/api/expert/ingest` | `blocks` → `chunks` 개수 (제목 블록은 청크에서 빠짐) |
| 2. 추천 | POST | `http://localhost:8080/api/expert/recommend` | `decision` · `score` · `routing` |
| 3. 근거 검증 | — | 응답의 `evidences` · `evidenceVerified` · `warnings` | 인용문이 `cloud-instances.txt` 원문과 일치하는지 |

```powershell
curl -X POST "http://localhost:8080/api/expert/ingest"
curl -X POST "http://localhost:8080/api/expert/recommend" -H "Content-Type: application/json; charset=UTF-8" -d "{\"vcpu\": 4, \"memGb\": 8, \"budget\": 100, \"workload\": \"일반 웹 애플리케이션 서버\"}"
```

**비교 실험**

| 요청 | 기대 |
|---|---|
| vcpu 4 · memGb 8 · budget 100 · 웹 서버 | `gp-medium` 추천, `AUTO_APPROVE` |
| vcpu 4 · memGb 32 · budget 200 · 인메모리 캐시 | 메모리 최적화(`r-medium`) 추천 |
| vcpu 16 · memGb 64 · budget 50 | 조건을 충족하는 인스턴스가 없음 → `판단 보류`, `HOLD` |
| vcpu 0 또는 workload 빈 값 | 400 Bad Request (LLM 호출 없음) |

## 6. 설명 가능성 (S9)

- **근거 없는 판단:** "gp-medium을 추천합니다" — 왜인지 알 수 없고, 틀렸을 때 원인도 추적할 수 없습니다.
- **근거 있는 판단:** `reason`(사람용 설명) + `evidences`(출처 · 원문 인용)를 함께 반환합니다.
  chap05에서 설계한 메타데이터(`source`)가 여기서 출처로 회수됩니다.

## 7. 주의 사항

- **LLM 판단은 "의사결정 지원"이지 "최종 결재"가 아닙니다** (S10). 의료·법률·금융 같은 고위험 도메인은 근거 제시와 사람 승인이 반드시 필요하며, 자동 실행은 금지입니다.
- **근거 문서는 가상의 자료입니다.** 실제 클라우드 사업자의 스펙이나 요금이 아닙니다.
- **chap05·06과 같은 `vector_store` 테이블을 씁니다.** `collection = "expert"`로 분리하며, `/ingest`를 다시 호출하면 이 장의 청크만 지우고 새로 적재합니다.
- **`/recommend`는 호출마다 LLM을 1번 호출합니다.** 임베딩은 검색 질의 1건만 계산합니다.
