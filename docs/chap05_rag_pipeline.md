# chap05_rag_pipeline — pgvector 기반 RAG 파이프라인

> 대응 강의 슬라이드: S05_RAG파이프라인_구축
> 소스 위치: `src/main/java/dev/first/myspringai/chap05_rag_pipeline`
> 실습 문서: `src/main/resources/docs/company-policy.txt` (가상의 사내 인사규정), `sample-contract.pdf` (가상의 개발 계약서)
> 목표: 문서 적재부터 질의응답까지 end-to-end RAG를 구현하고, **적재 품질이 검색 품질을 결정**함을 확인한다.

chap04의 `MiniRagDemo`와 같은 흐름을 두 가지만 바꿔 실전 구조로 만든 것입니다.

| 구분 | chap04 `MiniRagDemo` | chap05 |
|---|---|---|
| 저장소 | `SimpleVectorStore` (메모리, 재시작 시 소실) | **pgvector** (PostgreSQL, 데이터 유지) |
| 검색 → 근거 주입 → 생성 | 직접 구현 | **`QuestionAnswerAdvisor`** 한 줄 |

<!-- prereq:start -->
## 준비물

**의존성 (`pom.xml`)** — chap04까지의 의존성에 아래를 추가합니다.

| artifactId | 용도 |
|---|---|
| `spring-ai-vector-store-advisor` | `QuestionAnswerAdvisor` (검색 → 프롬프트 주입) — chap04부터 있음 |
| `spring-ai-pdf-document-reader` | `PagePdfDocumentReader` (PDF 페이지 단위 읽기) |
| `spring-ai-starter-vector-store-pgvector` | `PgVectorStore` 자동 구성 + JDBC · PostgreSQL 드라이버 |
| `spring-boot-docker-compose` (runtime, optional) | 앱 시작 시 루트의 `docker-compose.yml` 컨테이너 자동 시작 |

**파일 · 디렉토리**

| 경로 | 용도 |
|---|---|
| `docker-compose.yml` (프로젝트 루트) | pgvector 컨테이너 정의 (`pgvector/pgvector:pg16`, DB `ragdb`, 계정 `rag`/`ragpass`, 포트 5432) |
| `src/main/resources/docs/company-policy.txt` | 적재 대상 텍스트 (`IngestionService`, source=`company-policy.txt`) |
| `src/main/resources/docs/sample-contract.pdf` | 적재 대상 PDF (`IngestionService`, source=`sample-contract.pdf`) |
| `src/main/resources/application.properties` | `spring.datasource.*`, `spring.ai.vectorstore.pgvector.*`, `rag.top-k` |

- `rag.chunk-size`(기본 500)는 설정 파일에 없으면 코드의 기본값을 씁니다.
- DB 테이블 `vector_store`는 `initialize-schema=true`로 앱 시작 시 자동 생성됩니다. 이 장의 데이터는 메타데이터 `collection=rag-pipeline`으로 구분합니다.

**외부 준비**
- 환경 변수 `OPENAI_API_KEY`
- **Docker Desktop 실행** (컨테이너는 앱이 자동으로 띄움)
<!-- prereq:end -->

## 1. 실행 전 준비 — Docker (S6)

1. **Docker Desktop을 설치하고 실행**해 둡니다.
2. 프로젝트 루트의 `docker-compose.yml`이 pgvector 컨테이너를 정의합니다.

   | 항목 | 값 |
   |---|---|
   | 이미지 | `pgvector/pgvector:pg16` (pgvector 확장 포함) |
   | DB / 계정 / 비밀번호 | `ragdb` / `rag` / `ragpass` (로컬 실습 전용) |
   | 포트 | `5432` |

3. **앱을 실행하면 컨테이너가 자동으로 뜹니다.** (`spring-boot-docker-compose`)
   - 앱을 종료하면 컨테이너도 멈춥니다. 적재한 데이터는 볼륨(`pgdata`)에 남습니다.
   - 접속 정보는 `application.properties`의 `spring.datasource`에 직접 적습니다 (compose 파일의 계정과 동일).
     Docker Compose 연동은 이미지 이름이 `postgres`일 때만 접속 정보를 자동으로 만들어 주는데,
     `pgvector/pgvector` 이미지는 PostgreSQL로 인식되지 않기 때문입니다.
4. 앱 시작 시 `initialize-schema: true` 설정으로 vector 확장과 테이블(`vector_store`)이 자동 생성됩니다.

컨테이너를 직접 다룰 때는 아래 명령을 씁니다.
```powershell
docker compose ps        # 상태 확인 — STATUS가 (healthy)
docker compose down -v   # 컨테이너 + 적재 데이터 모두 삭제 (처음부터 다시 실습할 때)
```

## 2. 클래스 구성

S5 실습 아키텍처의 두 흐름(적재 / 질의)에 맞춰 패키지를 분리했음.

| 패키지 | 클래스 | 슬라이드 | 역할 |
|---|---|---|---|
| `controller` | `RagController` | S5 | `/api/rag/*` 엔드포인트. Service에 위임 |
| `ingest` | `IngestionService` | S9·S10·S12~S14 | 적재: Reader → Splitter → `vectorStore.add()` |
| `query` | `RagService` | S15·S16 | 질의: 검색, RAG 답변, RAG 미적용 답변 |

## 3. 파악 순서

1. **`IngestionService.ingestSample()`** (S9·S12·S13)
   - `TextReader`로 로딩 → 메타데이터 4필드(source · category · department · updated) 부여 → `TokenTextSplitter`로 청킹
2. **`IngestionService.replace()`** (S12·S14)
   - 같은 `source`의 기존 청크를 지운 뒤 `add()`. `add()` 안에서 임베딩과 저장이 함께 일어납니다.
3. **`IngestionService.ingestPdf()`** (S10)
   - `PagePdfDocumentReader`로 페이지 단위 로딩. 텍스트가 빈 페이지(스캔본)를 경고합니다.
4. **`RagService.search()`** (S16 STEP 2)
   - LLM 없이 `similaritySearch`만 수행. `source` 필터는 `FilterExpressionBuilder`로 만듭니다.
5. **`RagService` 생성자 → `ask()`** (S15)
   - `QuestionAnswerAdvisor`를 붙인 `ChatClient` 하나로 검색 → 근거 주입 → 생성이 끝납니다.
6. **`askWithoutRag()`** (S16 비교) — 같은 질문을 RAG 없이 호출합니다.

## 4. 실습 순서 (S16)

| STEP | 메서드 | URL | 확인할 것 |
|---|---|---|---|
| 1. 적재 | POST | `http://localhost:8080/api/rag/ingest` | 응답의 `documents` → `chunks` 개수, 로그 "원본 N건 → 청크 M건" |
| 1-2. PDF 적재 | POST | `http://localhost:8080/api/rag/ingest-pdf` | 페이지 5건 → 청크 수, 빈 페이지 경고 여부 |
| 2. 검색 검증 | GET | `http://localhost:8080/api/rag/search?q=연차` | 근거가 질문과 맞는지 **LLM 호출 전에** 육안 확인 |
| | GET | `http://localhost:8080/api/rag/search?q=계약금액&source=sample-contract.pdf` | `source` 필터로 문서 한정 |
| 3. 질의응답 | GET | `http://localhost:8080/api/rag/ask?q=연차는 며칠인가요?` | 답변이 문서 조항을 인용하는지 |
| 비교 | GET | `http://localhost:8080/api/rag/ask-norag?q=연차는 며칠인가요?` | 일반론 · 환각과의 차이 |

```powershell
curl.exe -X POST "http://localhost:8080/api/rag/ingest"
curl.exe -G "http://localhost:8080/api/rag/search" --data-urlencode "q=연차"
curl.exe -G "http://localhost:8080/api/rag/ask" --data-urlencode "q=연차는 며칠인가요?"
```

**적재는 한 번만 하면 됩니다.** 데이터가 DB에 남으므로 앱을 재시작해도 다시 적재할 필요가 없습니다.
다시 적재하면 같은 문서의 기존 청크를 지우고 새로 저장합니다(중복 없음).

## 5. 설정 (`application.properties`)

```properties
spring.datasource.url=jdbc:postgresql://localhost:5432/ragdb
# docker-compose.yml 의 POSTGRES_USER
spring.datasource.username=rag
# docker-compose.yml 의 POSTGRES_PASSWORD (로컬 실습 전용)
spring.datasource.password=ragpass
# 시작 시 확장·테이블 자동 생성
spring.ai.vectorstore.pgvector.initialize-schema=true
# text-embedding-3-small 출력 차원과 반드시 일치
spring.ai.vectorstore.pgvector.dimensions=1536
spring.ai.vectorstore.pgvector.index-type=HNSW
spring.ai.vectorstore.pgvector.distance-type=COSINE_DISTANCE
# 청크 크기 (토큰) — S06에서 실험
rag.chunk-size=500
# 검색 결과 개수
rag.top-k=4
```

## 6. 트러블슈팅 (S17)

| 증상 | 원인 | 해결 |
|---|---|---|
| 앱이 시작되지 않고 Docker 관련 오류 | Docker Desktop이 꺼져 있음 | Docker Desktop 실행 후 재시작 |
| `Failed to configure a DataSource: 'url' attribute is not specified` | `application.properties`에 `spring.datasource` 설정이 없음 | `url` · `username` · `password` 추가 (5. 설정 참고) |
| `Port 5432 ... already allocated` | PC에 PostgreSQL이 이미 실행 중 | 로컬 PostgreSQL 중지, 또는 compose 포트를 `"5433:5432"`로 변경 |
| 적재 시 dimension mismatch 오류 | `dimensions` ≠ 임베딩 모델 차원 | 차원을 맞추고 `docker compose down -v`로 테이블 재생성 |
| 검색 결과가 항상 0건 | 적재를 안 했거나, 빈 텍스트가 저장됨 | `/ingest` 먼저 호출, 적재 로그의 청크 수 확인 |
| 엉뚱한 근거가 검색됨 | 청크가 너무 크거나 노이즈 포함 | `rag.chunk-size` 조정 (S06에서 본격 실험) |
| 답변이 "문서에서 확인할 수 없습니다"만 반복 | 검색 결과에 정답 청크가 없음 | `/search`로 근거부터 확인, `top-k` 조정 |

## 7. 주의 사항

- **chap05부터는 Docker가 항상 필요합니다.** 앱이 시작될 때 DB에 접속하므로, chap01~04 API만 쓸 때도 컨테이너가 함께 뜹니다.
  DB 없이 chap01~04만 실행하려면 그 시점의 태그로 돌아갑니다: `git checkout chap04-done`
- **적재(`/ingest`, `/ingest-pdf`)는 임베딩 API를 호출합니다.** 문서 전체를 임베딩하므로 반복 호출 시 비용이 누적됩니다.
- **chap06과 같은 `vector_store` 테이블을 씁니다.** 모든 청크에 `collection = "rag-pipeline"` 메타데이터를 붙여 chap06(`collection = "tuning"`)과 분리합니다.
  삭제·검색은 항상 이 collection 안에서만 하므로 두 장의 데이터가 서로 지워지거나 섞이지 않습니다.
  `collection`이 없던 이전 버전으로 적재한 데이터는 검색되지 않으니 `/ingest`, `/ingest-pdf`를 한 번 다시 호출하세요.
- **비밀번호(`ragpass`)는 로컬 실습 전용입니다.** 실제 서버 비밀번호를 compose 파일에 직접 쓰지 마세요.
