package dev.first.myspringai.chap09_multimodal.controller;

import dev.first.myspringai.chap09_multimodal.service.AudioService;
import dev.first.myspringai.chap09_multimodal.service.ImageGenService;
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
 * 테스트 (PowerShell 에서는 curl.exe 사용)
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
    private final AudioService audioService;

    public MultimodalController(ImageGenService imageGenService,
                                VisionService visionService,
                                AudioService audioService) {
        this.imageGenService = imageGenService;
        this.visionService = visionService;
        this.audioService = audioService;
    }

    /** S6 이미지 생성 */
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

    /** S7 이미지 설명 */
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

    /** S7 영수증 → 구조화 객체 ★ */
    @PostMapping("/api/vision/receipt")
    public ResponseEntity<?> extractReceipt(@RequestParam("file") MultipartFile file) {
        String error = validateImage(file);
        if (error != null) {
            return badRequest(error);
        }
        MimeType mimeType = MimeTypeUtils.parseMimeType(file.getContentType());
        return ResponseEntity.ok(visionService.extractReceipt(file.getResource(), mimeType));
    }

    /** S8 STT */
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

    /** S9 TTS — mp3 파일로 내려받는다 */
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
