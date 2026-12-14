# chap09_multimodal — 멀티모달: 이미지 · 음성

> 대응 강의 슬라이드: S09_멀티모달_이미지음성
> 소스 위치: `src/main/java/dev/first/myspringai/chap09_multimodal`
> 목표: 이미지·음성도 ChatModel과 **같은 패턴(모델 주입 → call)** 으로 다룰 수 있음을 체감한다. 각 모달의 최소 동작 코드를 확인하고, 실무 적용 지점과 비용 감각을 잡는다.

<!-- prereq:start -->
## 준비물

**의존성 (`pom.xml`)** — 추가 의존성 없음.

| artifactId | 용도 |
|---|---|
| `spring-ai-starter-model-openai` | `ImageModel`(이미지 생성) · `OpenAiAudioTranscriptionModel`(STT) · `OpenAiAudioSpeechModel`(TTS) · Vision(`ChatClient` + `media()`) |
| `spring-boot-starter-webmvc` | 파일 업로드(`MultipartFile`) · 정적 리소스 제공(`/images/**`) |

**환경 변수 (선택)** — 영수증 OCR 방식(`/api/vision/receipt-ocr`)을 쓸 때만 `.env`에 `UPSTAGE_API_KEY`가 필요합니다. 없어도 앱은 기동됩니다. → [upstage_guide.md](upstage_guide.md)

**파일 · 디렉토리**

| 경로 | 용도 | git |
|---|---|---|
| `samples/emart.png` (프로젝트 루트) | Vision 영수증 추출 실습 입력 | 포함 |
| `uploads/` (프로젝트 루트) | 이미지 생성 결과 저장 폴더. 없으면 자동 생성, `/images/파일명`으로 제공 | 제외 (`.gitignore`) |
| `src/main/resources/application.properties` | `spring.servlet.multipart.*`(10MB), `spring.ai.openai.image.model` · `image.quality`, `spring.ai.openai.audio.*` | — |
| `speech.mp3` | `/api/tts` 실행 결과 (curl `-o`로 저장). STT 실습 입력으로 재사용 | 만들어지는 파일 |

**외부 준비**
- 환경 변수 `OPENAI_API_KEY`
- **OpenAI 프로젝트의 모델 허용** (대시보드 **Settings > Project > Limits**): 이미지 `gpt-image-2.5-flare`, STT `whisper-1`, TTS `gpt-4o-mini-tts`. 허용되지 않은 모델은 `400: The model '...' does not exist`로 거부됩니다.
- curl은 **프로젝트 루트에서** 실행합니다 (`samples/`, `uploads/` 상대 경로).

> ⚠️ 현재 `pom.xml`에 pgvector 의존성이 있어 이 장도 **Docker Desktop이 켜져 있어야** 앱이 시작됩니다.
<!-- prereq:end -->

## 1. 모달별 모델 (S4)

| 모달 | Spring AI 추상화 | 이 실습의 모델 (`application.properties`) | 슬라이드 |
|---|---|---|---|
| 이미지 생성 | `ImageModel` | `spring.ai.openai.image.model: gpt-image-2.5-flare` (`quality: medium`) | S6 |
| Vision (이미지 이해) | `ChatClient` + `media()` | 채팅 모델 그대로 (`gpt-4o-mini`) | S7 |
| STT (음성 → 텍스트) | `AudioTranscriptionModel` | `spring.ai.openai.audio.transcription.model: whisper-1` | S8 |
| TTS (텍스트 → 음성) | `SpeechModel` | `spring.ai.openai.audio.speech.model: gpt-4o-mini-tts` | S9 |

## 2. 클래스 구성

### 전체 흐름

```text
MultimodalController — 먼저 입력 검증 (형식 · 크기 · 글자 수, 잘못되면 모델 호출 없이 400)

[이미지 생성] GET  /api/image
   → ImageGenService : ImageModel.call(ImagePrompt) → base64 → uploads/ 저장
   → UploadResourceConfig : /images/** URL로 저장된 파일 제공

[Vision]      POST /api/vision/describe  (이미지 업로드)
   → VisionService : ChatClient + media(이미지) → 이미지 설명 (텍스트)
              POST /api/vision/receipt
   → VisionService : media(영수증) + entity(Receipt.class) → 이미지 → 객체

[STT]         POST /api/stt  (음성 업로드)
   → AudioService : AudioTranscriptionModel (whisper-1, language=ko) → 텍스트

[TTS]         GET  /api/tts
   → AudioService : SpeechModel (gpt-4o-mini-tts) → mp3
```

> 핵심: 모달마다 **모델 추상화(ImageModel · ChatClient+media · AudioTranscriptionModel · SpeechModel)만 다르고**
> 호출 모양은 ChatModel과 같다. 음성·이미지가 **텍스트/객체가 되는 순간** 앞 장의 RAG · 구조화 판정을 그대로 쓸 수 있다.

### 클래스 목록

| 패키지 | 클래스 | 슬라이드 | 역할 |
|---|---|---|---|
| `controller` | `MultimodalController` | S4 | 4개 모달 API, 입력 검증 (잘못된 입력은 모델 호출 없이 400) |
| `service` | `ImageGenService` | S6 | 이미지 생성. base64 응답은 `uploads/`에 저장 |
| `service` | `VisionService` | S7 | 이미지 설명 · 영수증 → `Receipt` 객체 |
| `service` | `AudioService` | S8 · S9 | STT (`language=ko`) · TTS (mp3) |
| `config` | `UploadResourceConfig` | S6 | `/images/**` → `uploads/` 폴더 연결 |

## 3. 파악 순서

1. **`ImageGenService`** (S6) — `imageModel.call(new ImagePrompt(...))`. ChatModel과 같은 모양입니다.
   응답은 모델마다 다릅니다. `gpt-image` 계열은 **base64만** 주므로 파일로 저장하고, `dall-e` 계열은 **만료되는 URL**을 줍니다.
   ⚠️ 호출 옵션을 `OpenAiImageOptions.builder()`로 만들 때 `.model(...)`을 빼면 Spring AI 기본값(`gpt-image-1-mini`)이 설정 파일 값을 덮어씁니다. 그래서 yml 값을 읽어 직접 넣습니다.
   ⚠️ OpenAI 프로젝트에서 허용된 모델만 쓸 수 있습니다. 허용되지 않은 모델은 `400: The model '...' does not exist`로 거부됩니다 (대시보드 **Settings > Project > Limits**에서 확인).
2. **`VisionService`** (S7) — `.user(u -> u.text(...).media(mimeType, image))`로 이미지를 첨부합니다.
   `extractReceipt()`는 `.entity(Receipt.class)`로 **이미지 → 객체**를 한 번에 얻습니다. chap02의 구조화 응답과 같은 기능입니다.
3. **`AudioService`** (S8 · S9) — STT는 `language("ko")`를 명시하는 것이 기본입니다. TTS는 `speechModel.call(text)` 한 줄입니다.
4. **`MultimodalController`** — 업로드 파일의 실제 형식(`Content-Type`)을 Vision에 넘기고, 형식·크기·글자 수를 먼저 검증합니다.

## 4. 실습 순서

| STEP | 요청 | 확인할 것 |
|---|---|---|
| 1. 이미지 생성 (S6) | `GET /api/image?prompt=노을 지는 바닷가의 등대, 수채화` | 응답의 `url`(`/images/xxxx.png`)을 브라우저로 열기. 생성에 수 초 이상 걸림 |
| 2. 이미지 설명 (S7) | `curl -F "file=@uploads/xxxx.png" http://localhost:8080/api/vision/describe` | STEP 1에서 만든 이미지를 Vision이 설명 |
| 3. 영수증 추출 (S7) | `curl -F "file=@samples/emart.png" http://localhost:8080/api/vision/receipt` | `receipt`(상호 · 날짜 · `items[name, quantity, unitPrice, amount]` · 합계 · 할인 · 결제금액) + `verified` · `warnings` · `notes`. 4-2에서 OCR 방식과 비교 |
| 4. TTS (S9) | `curl -o speech.mp3 "http://localhost:8080/api/tts?text=%EC%95%88%EB%85%95%ED%95%98%EC%84%B8%EC%9A%94"` | `speech.mp3` 재생 ("안녕하세요") |
| 5. STT (S8) | `curl -F "file=@speech.mp3" http://localhost:8080/api/stt` | STEP 4의 음성이 다시 텍스트로 |

- curl은 **프로젝트 루트에서** 실행합니다. 실습 입력 파일은 `samples/`에 있습니다.
- STEP 3 정답 (`samples/emart.png`) — 응답과 비교해 보세요.

  | 항목 | 정답 |
  |---|---|
  | `storeName` | 이마트 천호점 |
  | `date` | 2025-12-25 |
  | `subtotalAmount` · `totalAmount` | 523330 · 523330 (할인 0) |
  | `items` | 17개 (첫 품목: 델몬트 스파게티면 500g, 수량 2, 금액 7,600) |

  이미지 해상도가 낮아(271×844) Vision 방식은 품목 · 금액을 지어내는 경우가 많습니다. 이것이 관찰 포인트입니다 — **Vision 결과는 검증 없이 그대로 쓰면 안 됩니다.** (4-2 비교 참고)
- 직접 찍은 영수증으로 실습한다면 카드번호 등 개인정보를 가리고 쓰세요.
- STEP 4 → 5는 **TTS 결과를 STT로 되돌리는 실습**이라 별도 음성 파일이 필요 없습니다.

### 4-1. TTS → STT 왕복 실습 (speech.mp3 를 samples/ 에 두고 실행)

**왕복이란?** 텍스트를 음성으로 만들고(TTS), 그 음성을 다시 텍스트로 되돌리는(STT) 것입니다.

```text
"안녕하세요"  ──TTS(/api/tts)──▶  speech.mp3  ──STT(/api/stt)──▶  "안녕하세요"
   (원문)                          (음성 파일)                      (되돌아온 텍스트)
```

- 테스트용 음성 파일을 따로 구할 필요가 없고, **처음 넣은 문장이 정답**이라 결과를 바로 비교할 수 있습니다.
- 띄어쓰기 · 숫자 표기가 달라지면 그것이 STT 오인식 관찰 포인트입니다.

**① speech.mp3 만들기**

- 브라우저: `http://localhost:8080/api/tts?text=안녕하세요, 스프링 AI 수업입니다`
  → **브라우저의 기본 다운로드 폴더**에 저장됩니다 (서버 · 프로젝트 폴더가 아님).
  Windows `C:\Users\<사용자>\Downloads`, macOS `~/Downloads`. 같은 이름이 있으면 `speech (1).mp3`처럼 번호가 붙습니다.
  → 다운로드한 파일을 프로젝트 루트의 **`samples/`** 폴더로 옮깁니다.
- curl: `-o`로 저장 위치를 바로 지정할 수 있습니다 (프로젝트 루트에서 실행).

  ```powershell
  # Windows PowerShell
  curl.exe -o samples/speech.mp3 "http://localhost:8080/api/tts?text=%EC%95%88%EB%85%95%ED%95%98%EC%84%B8%EC%9A%94"
  ```

  ```bash
  # macOS / Linux
  curl -o samples/speech.mp3 "http://localhost:8080/api/tts?text=%EC%95%88%EB%85%95%ED%95%98%EC%84%B8%EC%9A%94"
  ```

**② STT로 되돌리기 (프로젝트 루트에서 실행)**

```powershell
# Windows PowerShell
curl.exe -F "file=@samples/speech.mp3" http://localhost:8080/api/stt
```

```bash
# macOS / Linux
curl -F "file=@samples/speech.mp3" http://localhost:8080/api/stt
```

**③ 확인**: 응답 JSON의 `text`가 ①에서 넣은 문장과 같은지 비교합니다.

> - 파일은 **curl이 읽어서 업로드**하므로, `@` 뒤 경로는 서버가 아니라 **명령을 실행하는 위치** 기준입니다.
> - 테스트 입력 파일은 `src/main/resources`가 아닌 **`samples/`** 에 둡니다. `resources` 아래 파일은 빌드 시 jar에 함께 포함되기 때문입니다. (영수증 이미지 `samples/emart.png`도 같은 폴더)

**입력 검증 (모델 호출 없이 400)**

| 경우 | 기준 |
|---|---|
| `prompt` · `text`가 비어 있음 | — |
| TTS 글자 수 초과 | 4096자 |
| Vision에 이미지가 아닌 파일 | png · jpeg · webp · gif만 허용 |
| STT에 음성이 아닌 파일 | mp3 · mp4 · mpeg · mpga · m4a · wav · webm 확장자만 허용 |
| 파일 크기 초과 | 10MB (`spring.servlet.multipart.max-file-size`) |

### 4-2. 영수증 판독 – Vision 방식 vs OCR 방식 비교

영수증을 객체로 바꾸는 방법은 두 가지입니다. 응답 형식(`ReceiptResult`)이 같아 결과를 바로 비교할 수 있습니다.

```text
[Vision] 이미지 ──▶ gpt-4o-mini (읽기 + 해석을 한 번에) ──▶ Receipt ──▶ 코드 검증
[OCR]    이미지 ──▶ Upstage OCR (글자만 읽기) ──▶ 텍스트 ──▶ LLM .entity() (해석 · 구조화) ──▶ Receipt ──▶ 코드 검증
```

| 방식 | 요청 | 구현 |
|---|---|---|
| Vision | `POST /api/vision/receipt` | `VisionService.extractReceipt()` – `media()` + `.entity()` |
| OCR | `POST /api/vision/receipt-ocr` (`.env`에 `UPSTAGE_API_KEY` 필요) | `UpstageOcrService.readText()` (RestClient → `POST https://api.upstage.ai/v1/document-digitization`, `model=ocr`) → `VisionService.extractReceiptFromText()` |

```powershell
curl.exe -F "file=@samples/emart.png" http://localhost:8080/api/vision/receipt
curl.exe -F "file=@samples/emart.png" http://localhost:8080/api/vision/receipt-ocr
```

**판독을 안정시키는 3단계 (두 방식 공통 – 특정 영수증에 맞춘 프롬프트 수정은 하지 않음)**
1. **타입 설계** – 품목을 `List<String>`이 아닌 `Item(name, quantity, unitPrice, amount)`로 받습니다. 한 줄의 정보를 필드로 나눠 담아, 모델이 "어느 열이 품목명인가"를 임의로 고르지 않게 합니다.
2. **일반 규칙 프롬프트** – "상품 코드 · 프로모션 코드는 name에 넣지 마라", "인쇄된 합계를 그대로 읽어라"처럼 어떤 가게에도 통하는 규칙만 둡니다.
3. **코드 검증** (chap07 근거 검증과 같은 원리)
   - 기본: `인쇄된 합계 − 할인 = 결제금액` → 어긋나면 `verified=false`
   - 품목 금액 합과 합계의 차이: 50% 이상이면 **경고**(판독 오류), 그보다 작으면 **참고**(`notes`) – 합계와 결제금액을 둘 다 잘못 읽은 경우를 잡기 위함

**비교 결과 (2026-12-15 실측, 채팅 모델 gpt-4o-mini)**

| 영수증 | 항목 | Vision | OCR | 정답 |
|---|---|---|---|---|
| `starbucks.jpg` (고해상도) | 품목명 | ❌ `SR2star`, `SR2star`, `1샷` (가운데 열 코드를 품목명으로 고름) | ✅ `카페라떼`, `카페라떼`, `1샷` | T)카페라떼, G)카페라떼, ㄴ1샷 |
| | 수량 · 금액 · 합계 · 할인 · 결제 | ✅ | ✅ | 4,400 / 5,200 / 800, 11,800 − 1,400 = 10,400 |
| `emart.png` (저해상도 271×844) | 품목 | ❌ 9~10개, 전부 지어냄 | ✅ 17개, 금액 모두 일치 (OCR 오타 2건: "스파게티먼", "240y") | 17개 |
| | 합계 · 결제금액 | ❌ 52,330 | ✅ 523,330 | 523,330 |
| | 검증 | `verified=false` – 품목 합과 193% 차이로 **오류 검출** | `verified=true` | – |

- **저해상도일수록 차이가 큽니다.** Vision은 읽지 못한 부분을 그럴듯하게 지어냅니다.
- OCR 응답에는 `ocrText`가 함께 나오므로, 틀린 값이 **읽기(OCR) 오류인지 해석(LLM) 오류인지** 구분할 수 있습니다.
- OCR 방식은 이미지가 필요 없어 **텍스트 전용 모델(예: Upstage Solar Pro 4)로도 구조화**할 수 있습니다.
- 비용: OCR 방식은 호출이 2회(OCR 페이지 과금 + LLM)입니다.

> ⚠️ **샘플 영수증은 실습용 가상 이미지라 금액이 서로 맞지 않습니다.** (starbucks: 품목 합 10,400 ≠ 합계 11,800 / emart: 품목 합 377,800 ≠ 합계 523,330)
> 그래서 OCR로 정확히 읽어도 `notes`에 "품목 금액 합과 합계가 다릅니다"가 나옵니다. 판독 오류가 아니라 **원본 이미지의 불일치를 검증이 찾아낸 것**입니다.

> 💡 수업 포인트: **LLM 하나로 다 하기보다 단계에 맞는 도구를 조합하고(읽기 = OCR, 해석 = LLM), 출력 구조를 설계하고, 결과는 코드로 검증한다.**

## 5. 실무 조합 — 콜센터 녹취 분석 (S10 · S11)

```
① 녹취 수집 → ② STT(language=ko) → ③ 전처리(화자 구분·개인정보 마스킹)
→ ④ RAG 검색(chap05) → ⑤ 구조화 판정(chap07) → ⑥ 리포트
```

- 음성이 **텍스트가 되는 순간** 앞 장에서 배운 RAG와 구조화 판정을 그대로 쓸 수 있습니다.
- STT 오인식은 뒤 단계 전체를 오염시킵니다. 전처리 품질이 파이프라인 품질의 상한입니다.
- 이 파이프라인은 코드로 구현되어 있지 않습니다. 설계 관점으로만 다룹니다.

## 6. 주의 사항

- **비용이 큽니다.** 이미지 생성과 Vision(이미지 1장 = 텍스트 수천 토큰 수준)은 텍스트 호출보다 비쌉니다. 반복 호출을 피하세요.
- **생성 이미지는 `uploads/`에 쌓입니다.** `.gitignore` 대상이며, 지워도 다음 생성 때 폴더가 다시 만들어집니다.
- **로그 크기.** `application.properties`의 `#logging.level.org.springframework.ai=DEBUG` 주석을 풀면 이미지 base64가 수 MB 단위로 콘솔에 찍힐 수 있습니다. 이 장 실습 때는 주석 상태로 두세요.
- **저작권·초상권.** 생성 이미지는 "최종 결과물"보다 "초안"에 가치가 있습니다. 서비스에 노출하기 전에 정책을 확인하세요 (S6).
- **통화 녹취는 민감 개인정보**입니다. 마스킹 · 보관 기간 · 동의 여부를 확인해야 합니다 (S11).
