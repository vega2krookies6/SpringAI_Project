package dev.first.myspringai.chap09_multimodal.controller;

import dev.first.myspringai.chap09_multimodal.service.AudioService;
import dev.first.myspringai.chap09_multimodal.service.ImageGenService;
import dev.first.myspringai.chap09_multimodal.service.UpstageOcrService;
import dev.first.myspringai.chap09_multimodal.service.VisionService;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MimeType;
import org.springframework.util.MimeTypeUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 멀티모달 실습 API — 4개 모달 데모
 * 슬라이드: S09_멀티모달_이미지음성 — S4 통일된 추상화 · S6 이미지 · S7 Vision · S8 STT · S9 TTS
 *
 * 모두 같은 패턴(모델을 주입받아 call)이라는 점을 강조한다. (S4 · S12)
 * 입력이 잘못되면 모델을 호출하지 않고 400 을 반환한다 (비용 방지).
 *
 * 테스트 (Windows PowerShell 은 curl.exe, macOS · Linux 터미널은 curl 사용 — 나머지 인자는 동일)
 *  ※ PowerShell 의 curl 은 Invoke-WebRequest 별칭이라 -F 옵션이 동작하지 않으므로 반드시 curl.exe
 *  [S6 이미지 생성] GET  http://localhost:8080/api/image?prompt=노을 지는 바닷가의 등대, 수채화
 *                  → 응답 url 을 브라우저로 연다 (예: http://localhost:8080/images/xxxx.png)
 *  [S7 이미지 설명] curl.exe -F "file=@uploads/xxxx.png" http://localhost:8080/api/vision/describe
 *  [S7 영수증]     curl.exe -F "file=@samples/emart.png" http://localhost:8080/api/vision/receipt
 *  [S9 TTS]        curl.exe -o speech.mp3 "http://localhost:8080/api/tts?text=%EC%95%88%EB%85%95%ED%95%98%EC%84%B8%EC%9A%94"
 *  [S8 STT]        curl.exe -F "file=@speech.mp3" http://localhost:8080/api/stt      ← TTS 결과를 다시 텍스트로
 */
@RestController
public class MultimodalController {

    /** Vision 이 받는 이미지 형식 */
    private static final Set<String> ALLOWED_IMAGE_TYPES =
            Set.of("image/png", "image/jpeg", "image/webp", "image/gif");
    /** Whisper 가 받는 음성 파일 확장자 */
    private static final Set<String> ALLOWED_AUDIO_EXTENSIONS =
            Set.of("mp3", "mp4", "mpeg", "mpga", "m4a", "wav", "webm");
    /** OpenAI TTS 입력 최대 글자 수 */
    private static final int MAX_TTS_CHARS = 4096;

    private static final String TTS_FILE_NAME = "speech.mp3";
    private static final MediaType AUDIO_MPEG = MediaType.parseMediaType("audio/mpeg");

    private static final String NOTE_LOCAL = "base64 응답을 uploads/ 에 저장했습니다. url 을 브라우저로 열어 확인하세요.";
    private static final String NOTE_REMOTE = "원격 URL 은 만료됩니다. 실무에서는 즉시 스토리지에 저장하세요. (S6)";

    private final ImageGenService imageGenService;
    private final VisionService visionService;
    private final UpstageOcrService upstageOcrService;
    private final AudioService audioService;

    public MultimodalController(ImageGenService imageGenService,
                                VisionService visionService,
                                UpstageOcrService upstageOcrService,
                                AudioService audioService) {
        this.imageGenService = imageGenService;
        this.visionService = visionService;
        this.upstageOcrService = upstageOcrService;
        this.audioService = audioService;
    }

    /**
     * S6 이미지 생성 — 텍스트 프롬프트 → 이미지 (ImageModel)
     *
     * 테스트 방법
     *  1) 브라우저 (한글 그대로 입력 가능)
     *     GET http://localhost:8080/api/image?prompt=노을 지는 바닷가의 등대, 수채화
     *  2) PowerShell (Windows)  /  macOS · Linux 는 curl.exe 대신 curl
     *     curl.exe "http://localhost:8080/api/image?prompt=lighthouse%20at%20sunset%2C%20watercolor"
     *     curl "http://localhost:8080/api/image?prompt=lighthouse%20at%20sunset%2C%20watercolor"   ← macOS / Linux (터미널)
     *  3) 확인
     *     - 응답 JSON 의 url 을 브라우저로 연다 (예: http://localhost:8080/images/xxxx.png)
     *     - 프로젝트 루트 uploads/ 폴더에 png 파일이 생겼는지 (gpt-image 계열은 base64 → 로컬 저장)
     *  4) 입력 검증: GET http://localhost:8080/api/image?prompt=   → 400 (모델 호출 없음)
     *  ⚠️ 이미지 생성은 호출당 비용이 크다 — 수업 중 반복 호출 주의
     */
    @GetMapping("/api/image")
    public ResponseEntity<Map<String, Object>> generateImage(@RequestParam(defaultValue = "") String prompt) {
        if (prompt.isBlank()) {
            return badRequest("prompt 가 비어 있습니다.");
        }
        ImageGenService.GeneratedImage image = imageGenService.generate(prompt);
        return ResponseEntity.ok(Map.of(
                "prompt", prompt,
                "url", image.url(),
                "note", image.savedLocally() ? NOTE_LOCAL : NOTE_REMOTE));
    }

    /**
     * S7 이미지 설명 — 이미지 업로드 → 텍스트 설명 (ChatClient + media)
     *
     * 테스트 방법 (multipart 업로드라 브라우저 주소창으로는 불가)
     *  1) PowerShell (Windows) / 터미널 (macOS · Linux) — 프로젝트 루트에서 실행 (@ 뒤 경로는 실행 위치 기준)
     *     curl.exe -F "file=@uploads/xxxx.png" http://localhost:8080/api/vision/describe
     *     curl -F "file=@uploads/xxxx.png" http://localhost:8080/api/vision/describe   ← macOS / Linux (터미널)
     *     → /api/image 로 만든 이미지를 다시 설명시키면 "생성 → 이해" 왕복을 확인할 수 있다
     *  2) Postman: POST, Body > form-data, key=file (타입 File), 이미지 선택
     *  3) 확인: 응답 JSON 의 description
     *  4) 입력 검증: 이미지가 아닌 파일 (예: -F "file=@pom.xml") → 400 (모델 호출 없음)
     *     허용 형식: png · jpeg · webp · gif
     */
    @PostMapping("/api/vision/describe")
    public ResponseEntity<Map<String, Object>> describe(@RequestParam("file") MultipartFile file) {
        String error = validateImage(file);
        if (error != null) {
            return badRequest(error);
        }
        MimeType mimeType = MimeTypeUtils.parseMimeType(file.getContentType());
        return ResponseEntity.ok(Map.of(
                "filename", String.valueOf(file.getOriginalFilename()),
                "description", String.valueOf(visionService.describe(file.getResource(), mimeType))));
    }

    /**
     * S7 영수증 → 구조화 객체 ★ — 이미지 → Receipt 객체 (media + entity)
     *
     * 테스트 방법
     *  1) PowerShell (Windows) / 터미널 (macOS · Linux) — 프로젝트 루트에서 실행
     *     curl.exe -F "file=@samples/emart.png" http://localhost:8080/api/vision/receipt
     *     curl -F "file=@samples/emart.png" http://localhost:8080/api/vision/receipt   ← macOS / Linux (터미널)
     *  2) Postman: POST, Body > form-data, key=file (타입 File), samples/emart.png 선택
     *  3) 확인: 응답이 자연어가 아니라 JSON 객체인지 (VisionService.ReceiptResult)
     *     { "receipt": { "storeName", "date", "items": [{name, quantity, unitPrice, amount}], "subtotalAmount", "discountAmount", "totalAmount" },
     *       "itemSum": 품목 금액 합, "verified": 합계 − 할인 = 결제금액 여부, "warnings": [...], "notes": [참고] }
     *     → 영수증 이미지와 비교 + verified=false 면 warnings 로 판독 오류 위치 확인 (chap07 근거 검증과 같은 원리)
     *     고해상도 예시: curl.exe -F "file=@samples/starbucks.jpg" http://localhost:8080/api/vision/receipt
     *  4) 입력 검증: 이미지가 아닌 파일 → 400
     */
    @PostMapping("/api/vision/receipt")
    public ResponseEntity<?> extractReceipt(@RequestParam("file") MultipartFile file) {
        String error = validateImage(file);
        if (error != null) {
            return badRequest(error);
        }
        MimeType mimeType = MimeTypeUtils.parseMimeType(file.getContentType());
        return ResponseEntity.ok(visionService.extractReceipt(file.getResource(), mimeType));
    }

    /**
     * S7 확장 — 영수증 → 구조화 객체 (OCR 방식: Upstage OCR 이 읽고, LLM 이 구조화)
     * /api/vision/receipt (Vision 방식) 과 같은 응답 형식(ReceiptResult)이라 결과를 바로 비교할 수 있다.
     *
     * 테스트 방법 (.env 에 UPSTAGE_API_KEY 필요)
     *  curl.exe -F "file=@samples/starbucks.jpg" http://localhost:8080/api/vision/receipt-ocr
     *  curl -F "file=@samples/emart.png" http://localhost:8080/api/vision/receipt-ocr   ← macOS / Linux
     *  응답에 ocrText 가 포함된다 → 오류가 "읽기(OCR)" 단계인지 "해석(LLM)" 단계인지 구분할 수 있다
     */
    @PostMapping("/api/vision/receipt-ocr")
    public ResponseEntity<?> extractReceiptViaOcr(@RequestParam("file") MultipartFile file) {
        String error = validateImage(file);
        if (error != null) {
            return badRequest(error);
        }
        String ocrText = upstageOcrService.readText(file.getResource());          // ① 읽기 (OCR)
        VisionService.ReceiptResult result = visionService.extractReceiptFromText(ocrText);  // ② 구조화 + ③ 검증
        Map<String, Object> body = new HashMap<>();
        body.put("result", result);
        body.put("ocrText", ocrText);
        return ResponseEntity.ok(body);
    }

    /**
     * S8 STT — 음성 파일 → 텍스트 (AudioTranscriptionModel, whisper-1, language=ko)
     *
     * 테스트 방법
     *  1) 음성 파일 준비 — 아래 /api/tts 로 만든 speech.mp3 를 쓰면 편하다 (TTS → STT 왕복)
     *  2) PowerShell (Windows) / 터미널 (macOS · Linux) — (speech.mp3 가 있는 폴더에서 실행)
     *     curl.exe -F "file=@speech.mp3" http://localhost:8080/api/stt
     *     curl -F "file=@speech.mp3" http://localhost:8080/api/stt   ← macOS / Linux (터미널)
     *  3) Postman: POST, Body > form-data, key=file (타입 File), 음성 파일 선택
     *  4) 확인: 응답 JSON 의 text 가 TTS 에 넣은 문장과 같은지
     *  5) 입력 검증: 확장자가 음성이 아닌 파일 → 400
     *     허용 확장자: mp3 · mp4 · mpeg · mpga · m4a · wav · webm
     */
    @PostMapping("/api/stt")
    public ResponseEntity<Map<String, Object>> transcribe(@RequestParam("file") MultipartFile file) {
        String error = validateAudio(file);
        if (error != null) {
            return badRequest(error);
        }
        return ResponseEntity.ok(Map.of(
                "filename", String.valueOf(file.getOriginalFilename()),
                "text", String.valueOf(audioService.transcribe(file.getResource()))));
    }

    /**
     * S9 TTS — 텍스트 → 음성 mp3 (SpeechModel, gpt-4o-mini-tts)
     *
     * 테스트 방법
     *  1) 브라우저: GET http://localhost:8080/api/tts?text=안녕하세요, 스프링 AI 수업입니다
     *     → speech.mp3 파일이 다운로드된다 (attachment)
     *  2) PowerShell (Windows) / 터미널 (macOS · Linux) — (-o 로 파일 저장, 한글은 URL 인코딩 필요)
     *     curl.exe -o speech.mp3 "http://localhost:8080/api/tts?text=%EC%95%88%EB%85%95%ED%95%98%EC%84%B8%EC%9A%94"
     *     curl -o speech.mp3 "http://localhost:8080/api/tts?text=%EC%95%88%EB%85%95%ED%95%98%EC%84%B8%EC%9A%94"   ← macOS / Linux (터미널)
     *     (= text=안녕하세요)
     *  3) 확인: speech.mp3 를 재생 → 이어서 /api/stt 에 올려 텍스트로 되돌아오는지
     *  4) 입력 검증: text 가 비었거나 4096자 초과 → 400 (모델 호출 없음)
     */
    @GetMapping("/api/tts")
    public ResponseEntity<?> tts(@RequestParam(defaultValue = "") String text) {
        if (text.isBlank()) {
            return badRequest("text 가 비어 있습니다.");
        }
        if (text.length() > MAX_TTS_CHARS) {
            return badRequest("text 는 %d자 이하여야 합니다. (현재 %d자)".formatted(MAX_TTS_CHARS, text.length()));
        }
        byte[] mp3 = audioService.speak(text);
        return ResponseEntity.ok()
                .contentType(AUDIO_MPEG)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(TTS_FILE_NAME).build().toString())
                .body(mp3);
    }

    // ===== 입력 검증 =====

    /** 이미지 파일 검증. 문제가 없으면 null, 있으면 오류 메시지를 반환한다. */
    private String validateImage(MultipartFile file) {
        if (file.isEmpty()) {
            return "파일이 비어 있습니다.";
        }
        String contentType = file.getContentType();
        if (contentType == null || !ALLOWED_IMAGE_TYPES.contains(contentType.toLowerCase(Locale.ROOT))) {
            return "이미지 파일만 올릴 수 있습니다. 허용 형식: " + ALLOWED_IMAGE_TYPES + " (현재: " + contentType + ")";
        }
        return null;
    }

    /** 음성 파일 검증. 확장자로 형식을 판단한다 (클라이언트마다 Content-Type 이 제각각이므로). */
    private String validateAudio(MultipartFile file) {
        if (file.isEmpty()) {
            return "파일이 비어 있습니다.";
        }
        String name = file.getOriginalFilename();
        String ext = (name != null && name.contains("."))
                ? name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT) : "";
        if (!ALLOWED_AUDIO_EXTENSIONS.contains(ext)) {
            return "음성 파일만 올릴 수 있습니다. 허용 확장자: " + ALLOWED_AUDIO_EXTENSIONS + " (현재: " + name + ")";
        }
        return null;
    }

    private static ResponseEntity<Map<String, Object>> badRequest(String message) {
        Map<String, Object> body = new HashMap<>();
        body.put("error", message);
        return ResponseEntity.badRequest().body(body);
    }
}
