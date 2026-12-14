# Upstage 사용 가이드 – 채팅(Solar Pro 4) · OCR

OpenAI 외에 **Upstage**를 함께 쓸 수 있습니다. 이 프로젝트에서는 **채팅과 OCR에만** 사용합니다.
여러 장(chap01~09)에 걸친 주제라 별도 문서로 정리했습니다.

| 기능 | 공급자 | 사용 장 | 비고 |
|---|---|---|---|
| 채팅 (Chat · 구조화 응답 · RAG 답변 생성 · Tool 호출) | OpenAI **또는** Upstage Solar Pro 4 | chap01~08 | 설정 3줄로 전환 |
| OCR (영수증 글자 읽기) | Upstage Document Digitization | chap09 | `/api/vision/receipt-ocr` |
| 임베딩 (RAG 검색) | **OpenAI만** (`text-embedding-3-small`) | chap04~07 | Upstage로 바꾸지 않음 – 3장 |
| Vision · 이미지 생성 · STT · TTS | **OpenAI만** | chap09 | Solar Pro 4는 텍스트 전용 |

## 준비물

- Upstage 콘솔에서 발급한 API Key를 `.env`에 추가합니다. (Git 커밋 금지)
  ```env
  UPSTAGE_API_KEY=
  ```
- IntelliJ로 실행한다면 Run Configuration > Environment variables에도 `UPSTAGE_API_KEY`를 넣습니다.
- 키가 없어도 앱은 기동됩니다. (`upstage.api-key=${UPSTAGE_API_KEY:}` – 콜론 뒤가 빈 기본값) Upstage 기능을 호출할 때만 401이 납니다.

---

## 1. 채팅 – Solar Pro 4로 전환 (chap01~08)

Upstage는 **OpenAI 호환 API**를 제공하므로, 코드 수정 없이 `spring-ai-starter-model-openai`의 **채팅 설정만** 바꿉니다.

`application.properties`의 주석 블록을 사용합니다.
```properties
# 기본값 줄은 주석 처리
#spring.ai.openai.chat.model=gpt-4o-mini

# 아래 3줄 주석 해제
spring.ai.openai.chat.base-url=https://api.upstage.ai/v1
spring.ai.openai.chat.api-key=${UPSTAGE_API_KEY}
spring.ai.openai.chat.model=solar-pro4
```

- `spring.ai.openai.chat.*` 속성이라 **채팅에만** 적용됩니다. 임베딩 · 이미지 · 음성은 기존 `OPENAI_API_KEY`로 계속 동작합니다.
- Spring AI 2.0은 OpenAI 공식 Java SDK를 쓰므로 `base-url`에 **`/v1`까지 포함**해야 합니다.
- 속성 이름은 Spring AI 2.0.3 jar의 설정 메타데이터에서 확인했습니다.

**검증 결과 (2026-12-15)**

| 예제 | 결과 |
|---|---|
| chap01 Chat (`/api/chat`) | ✅ |
| chap02 구조화 응답 (`/api/movies/one`) | ✅ |
| chap05 RAG (`/api/rag/ask`) – 임베딩은 OpenAI, 답변 생성만 Solar | ✅ 근거 조항까지 정확 |
| chap08 Tool (`/api/tool/ask`) | ✅ `@Tool` 호출 성공 |
| chap09 Vision (`/api/vision/receipt`) | ❌ `400: Image input is not allowed for this model` |

> 💡 수업 포인트: **Spring AI의 추상화 덕분에 코드 수정 없이 설정만으로 모델 공급자를 바꿀 수 있습니다.**
> 단, chap09 Vision처럼 모델이 지원하지 않는 기능은 공급자를 바꾸면 동작하지 않습니다.

## 2. OCR – Document Digitization (chap09)

영수증 이미지를 **OCR로 읽고(Upstage), LLM이 구조화**하는 방식입니다. 자세한 비교는 [chap09_multimodal.md](chap09_multimodal.md) 4-2절을 참고하세요.

```properties
upstage.ocr.url=https://api.upstage.ai/v1/document-digitization
upstage.api-key=${UPSTAGE_API_KEY:}
```

| 구성 | 내용 |
|---|---|
| 호출 클래스 | `chap09_multimodal/service/UpstageOcrService` – Spring AI가 아닌 `RestClient` 일반 REST 호출 |
| 요청 | `POST` multipart – `document`(파일), `model=ocr`, 헤더 `Authorization: Bearer {UPSTAGE_API_KEY}` |
| 응답 | 최상위 `text` 필드에 전체 인식 텍스트 |
| 테스트 | `curl.exe -F "file=@samples/emart.png" http://localhost:8080/api/vision/receipt-ocr` |
| 비용 | 페이지 단위 과금 (응답의 `numBilledPages`) |

- OCR 방식은 이미지가 필요 없으므로, 구조화 단계에 **텍스트 전용 모델(Solar Pro 4)도 사용**할 수 있습니다.

## 3. 임베딩은 Upstage로 바꾸지 않습니다

Upstage 임베딩(`solar-embedding-2-query` / `-passage`)도 OpenAI 호환 API로 호출은 되지만, 이 프로젝트에서는 **사용하지 않습니다.**

| 이유 | 설명 |
|---|---|
| 차원이 다름 | Upstage 1024차원 ↔ 현재 PGvector 설정 1536차원 → 설정 변경 + 문서 전체 재적재 필요 |
| query / passage 짝 | Upstage는 문서는 `-passage`, 질문은 `-query`로 임베딩하도록 설계됨. Spring AI `VectorStore`는 EmbeddingModel 하나로 적재 · 검색을 모두 처리 |
| 점수 범위가 다름 | 샘플 측정에서 Upstage 0.44~0.60, OpenAI 0.19~0.40 → chap06에서 정한 `similarity-threshold` 등을 다시 캘리브레이션해야 함 |

> ⚠️ `spring.ai.openai.embedding.*` 속성은 바꾸지 마세요. 채팅만 Upstage로 바꿔도 RAG는 정상 동작합니다. (검색 = OpenAI 임베딩, 답변 생성 = Solar)
