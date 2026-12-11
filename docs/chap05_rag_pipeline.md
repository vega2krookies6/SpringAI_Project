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

```xml
<!-- 버전은 spring-ai-bom(2.0.3) · Spring Boot parent가 관리하므로 <version>을 쓰지 않습니다 -->
<dependency>
    <groupId>org.springframework.ai</groupId>
    <artifactId>spring-ai-pdf-document-reader</artifactId>
</dependency>
<dependency>
    <groupId>org.springframework.ai</groupId>
    <artifactId>spring-ai-starter-vector-store-pgvector</artifactId>
</dependency>
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-docker-compose</artifactId>
    <scope>runtime</scope>
    <optional>true</optional>
</dependency>
```

### 의존성별 상세 설명

**① `spring-ai-pdf-document-reader` — PDF를 `Document`로 읽기**
- PDF 파일을 페이지 단위로 읽어 Spring AI의 `Document`(텍스트 + 메타데이터) 목록으로 바꿉니다. 내부적으로 Apache PDFBox를 사용합니다.
- 코드: `IngestionService`의 `PagePdfDocumentReader` · `PdfDocumentReaderConfig`
- 메타데이터에 페이지 번호가 들어가므로, 답변 근거가 "몇 페이지"인지 추적할 수 있습니다.
- 텍스트 파일용 `TextReader`와 청킹용 `TokenTextSplitter`는 기본 스타터에 들어 있어 따로 추가하지 않습니다.
- ⚠️ 스캔한 이미지 PDF는 글자를 읽지 못합니다 (OCR 아님). 텍스트를 선택·복사할 수 있는 PDF만 적재됩니다.

**② `spring-ai-starter-vector-store-pgvector` — 벡터 저장소를 PostgreSQL로**
- `VectorStore` 인터페이스의 구현체 `PgVectorStore`를 **자동으로 Bean 등록**합니다. 코드는 `VectorStore`만 주입받으므로, chap04의 `SimpleVectorStore`에서 저장소만 바뀌고 사용법은 같습니다.
- 함께 들어오는 것: Spring JDBC(`JdbcTemplate`) · HikariCP 커넥션 풀 · PostgreSQL JDBC 드라이버
- `application.properties`의 설정으로 동작이 정해집니다.

  | 설정 | 값 | 의미 |
  |---|---|---|
  | `spring.ai.vectorstore.pgvector.initialize-schema` | `true` | 앱 시작 시 `vector_store` 테이블 · 인덱스 자동 생성 |
  | `spring.ai.vectorstore.pgvector.dimensions` | `1536` | 임베딩 벡터 길이. `text-embedding-3-small`의 출력 길이와 **반드시 같아야 함** |
  | `spring.ai.vectorstore.pgvector.index-type` | `HNSW` | 근사 최근접 검색 인덱스 (빠른 검색) |
  | `spring.ai.vectorstore.pgvector.distance-type` | `COSINE_DISTANCE` | 유사도 계산 방식 (chap04의 코사인 유사도와 같은 개념) |

- ⚠️ 이 의존성은 classpath에 **있기만 해도 DataSource를 만들고 DB에 접속**합니다. 그래서 chap05 이후에는 **다른 장을 실습할 때도 DB(Docker)가 필요**합니다.
- ⚠️ 임베딩 모델을 바꿔 벡터 길이가 달라지면 기존 테이블과 맞지 않아 오류가 납니다. 테이블을 지우고 다시 적재해야 합니다.

**③ `spring-boot-docker-compose` — DB 컨테이너 자동 실행 (개발 편의)**
- 앱을 실행하면 프로젝트 루트의 `docker-compose.yml`을 찾아 **`docker compose up`을 대신 실행**하고, 컨테이너가 준비(healthcheck 통과)될 때까지 기다립니다.
- 컨테이너의 접속 정보(호스트 · 포트 · 계정)를 읽어 DataSource에 **자동으로 연결**합니다.
- `runtime` : 코드에서 직접 쓰는 클래스가 없고 실행할 때만 필요합니다.
- `optional` : 이 프로젝트를 의존성으로 가져가는 다른 프로젝트에는 전달되지 않습니다.
- 개발용 기능입니다. Spring Boot Maven 플러그인이 실행 jar를 만들 때 이 모듈을 빼므로, 운영 환경(`java -jar`)에서는 동작하지 않습니다. 운영에서는 DB 접속 정보를 직접 설정합니다.
- 기본 설정(`start_and_stop`)에서는 앱을 종료하면 컨테이너도 **정지**됩니다. 컨테이너를 지우는 것은 아니며, 데이터는 볼륨 `pgdata`에 남아 다음 실행 때 그대로 쓰입니다.
- 앱을 띄우기 전에 이미 컨테이너가 실행 중이었다면, 새로 시작하지 않고 그 컨테이너에 연결합니다.

**참고 — `spring-ai-vector-store-advisor` (chap04부터 있음)**
- `QuestionAnswerAdvisor`가 들어 있습니다. 질문으로 `VectorStore`를 검색하고, 찾은 문서를 프롬프트에 넣는 일을 대신합니다.
- 저장소 종류(Simple · pgvector)와 무관하게 `VectorStore` 인터페이스만 사용하므로 chap04 · chap05 모두에서 동작합니다.
- Advisor 전반은 [advisor_guide.md](advisor_guide.md)를 참고하세요.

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
curl -X POST "http://localhost:8080/api/rag/ingest"
curl -G "http://localhost:8080/api/rag/search" --data-urlencode "q=연차"
curl -G "http://localhost:8080/api/rag/ask" --data-urlencode "q=연차는 며칠인가요?"
```

### 4-1. RAG 적용 · 미적용 비교 질문

문서에만 있는 구체적인 숫자를 묻는 질문입니다. `/ask`와 `/ask-norag`에 **같은 질문**을 넣어 비교합니다.
질문마다 서로 다른 조항 2개를 묻기 때문에, 검색 결과(`top-k=4`) 안에 두 근거가 모두 들어오는지도 함께 볼 수 있습니다.

| 문서 | 질문 | 정답 (근거 조항) |
|---|---|---|
| `company-policy.txt` | 유연근무 신청은 매월 몇일까지 신청해야 하나요? 그리고 신규입사자의 재택근무 신청은 언제 부터 할 수 있나요? | 매월 **25일**까지 익월분 (제4조 ③) / 입사 후 **3개월** 경과 시점부터 (제5조 ②) |
| `company-policy.txt` | 연차휴가는 사용일 며칠 전까지 신청해야 하나요? 그리고 재택근무자의 사무용 의자 구입비는 얼마까지 지원되나요? | 사용 예정일 **3일 전**까지 (제12조 ④) / **30만원** 한도 (제23조 ②) |
| `sample-contract.pdf` | 무상 하자보증기간은 얼마인가요? 그리고 갑은 검수 요청을 받은 후 며칠 이내에 결과를 통보해야 하나요? | 최종검수 완료일로부터 **6개월** (제9조 1항) / 검수 요청일로부터 **10영업일 이내** (제5조 2항) |

```text
http://localhost:8080/api/rag/ask?q=연차휴가는 사용일 며칠 전까지 신청해야 하나요? 그리고 재택근무자의 사무용 의자 구입비는 얼마까지 지원되나요?
http://localhost:8080/api/rag/ask-norag?q=연차휴가는 사용일 며칠 전까지 신청해야 하나요? 그리고 재택근무자의 사무용 의자 구입비는 얼마까지 지원되나요?

http://localhost:8080/api/rag/ask?q=무상 하자보증기간은 얼마인가요? 그리고 갑은 검수 요청을 받은 후 며칠 이내에 결과를 통보해야 하나요?
http://localhost:8080/api/rag/ask-norag?q=무상 하자보증기간은 얼마인가요? 그리고 갑은 검수 요청을 받은 후 며칠 이내에 결과를 통보해야 하나요?
```

**관찰 포인트**
- `/ask` : 정답의 숫자를 그대로 답하는지
- `/ask-norag` : "회사마다 다릅니다" 같은 일반론으로 답하거나, 그럴듯한 다른 숫자를 지어내는지 (환각)
- PDF 질문은 `ingest-pdf`로 적재한 뒤에만 정답이 나옵니다. 오답이면 `/api/rag/search?q=하자보증&source=sample-contract.pdf`로 검색 결과부터 확인합니다.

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

### 5-1. pgvector 속성 상세 설명

#### ① `dimensions=1536` — 벡터 길이 (임베딩 차원)

- 임베딩 모델은 문장 하나를 **숫자 N개짜리 배열**(벡터)로 바꿉니다. 그 N이 차원입니다.
- `text-embedding-3-small`은 **1536개**의 숫자를 출력합니다 (chap04 `EmbeddingSimilarityDemo`의 `임베딩 차원 = 1536` 출력으로 확인).
- 이 값으로 테이블 컬럼이 `embedding vector(1536)`로 만들어집니다. 그래서 **모델 출력 차원과 반드시 같아야** 합니다.

| 임베딩 모델 | 차원 |
|---|---|
| `text-embedding-3-small` | 1536 |
| `text-embedding-3-large` | 3072 |
| `text-embedding-ada-002` | 1536 |

> ⚠️ 모델을 바꾸면 차원도 바꿔야 합니다. 테이블은 이미 이전 차원으로 만들어져 있으므로 `docker compose down -v`로 지우고 다시 적재해야 합니다. 안 하면 6장의 `dimension mismatch` 오류가 납니다.
> 💡 값을 비워 두면 Spring AI가 EmbeddingModel에 물어 차원을 자동으로 정하지만, 수업에서는 명시해서 "차원이 맞아야 한다"는 점을 드러냅니다.

#### ② `index-type=HNSW` — 검색 인덱스 종류

벡터가 수만~수백만 개가 되면, 질문 벡터와 **모든** 벡터를 하나씩 비교하는 방식은 느려집니다. 인덱스는 이 비교를 빠르게 해 주는 "목차"입니다.

| 값 | 방식 | 특징 |
|---|---|---|
| `NONE` | 인덱스 없음 → 전체 비교 | 정확도 100%, 데이터가 많아지면 느림 |
| `IVFFLAT` | 벡터를 여러 묶음(클러스터)으로 나눠 가까운 묶음만 검색 | 생성이 빠르고 메모리를 적게 씀. 데이터를 넣은 **뒤에** 만들어야 효과가 남 |
| **`HNSW`** (기본값) | 벡터를 여러 층의 그래프로 연결해 가까운 이웃을 따라가며 검색 | 검색이 빠르고 정확도가 높음. 메모리를 더 쓰고, 데이터가 비어 있어도 미리 만들어 둘 수 있음 |

- HNSW와 IVFFLAT은 **근사(Approximate) 최근접 검색**입니다. 아주 드물게 진짜 1등 문서를 놓칠 수 있지만, 그 대신 훨씬 빠릅니다.
- 실습 데이터는 청크 수십 개라 차이를 체감하기 어렵습니다. 운영 규모를 생각해 기본값인 HNSW를 씁니다.

#### ③ `distance-type=COSINE_DISTANCE` — 거리 계산 방식

"두 벡터가 얼마나 가까운가"를 재는 공식입니다.

| 값 | pgvector 연산자 | 의미 |
|---|---|---|
| **`COSINE_DISTANCE`** (기본값) | `<=>` | 방향(각도)만 비교. 거리 = 1 − 코사인 유사도 |
| `EUCLIDEAN_DISTANCE` | `<->` | 두 점 사이의 직선 거리 |
| `NEGATIVE_INNER_PRODUCT` | `<#>` | 내적(dot product)에 −1을 곱한 값 |

- chap04에서 직접 계산한 **코사인 유사도**와 같은 개념입니다. 거리는 작을수록, 유사도는 클수록 가깝습니다.
  - 예: 유사도 0.86 → 거리 0.14
- `/api/rag/search` 결과의 `score`는 Spring AI가 다시 유사도(클수록 가까움)로 바꿔 준 값입니다.
- OpenAI 임베딩은 길이가 1로 정규화되어 있어서 세 방식의 **순위가 거의 같습니다**. 텍스트 검색에서는 관례적으로 코사인을 씁니다.

> ⚠️ `index-type`과 `distance-type`도 테이블과 인덱스를 **처음 만들 때** 반영됩니다. 바꾼 뒤에는 `docker compose down -v`로 재생성하세요.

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
