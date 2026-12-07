package dev.first.myspringai.chap02_chatmodel_advanced;

import dev.first.myspringai.chap02_chatmodel_advanced.service.MemoryChatService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;

/**
 * Section 2. ChatModel 심화 — 대화 기억 Web 계층
 * 슬라이드: docs/ppt/S02_ChatModel_심화.pptx
 * S16 동기 대화 · S18 스트리밍 버전 · S19 TTFT · S20 실습 미션
 *
 * Controller는 HTTP만 담당하고, 대화 로직은 MemoryChatService에 위임합니다.
 *
 *  - 동기 대화     → POST /api/chat/{conversationId}
 *  - 스트리밍 대화  → GET  /api/chat/{conversationId}/stream
 */
@RestController
@RequestMapping("/api/chat")
public class MemoryChatController {

    private final MemoryChatService memoryChatService;

    public MemoryChatController(MemoryChatService memoryChatService) {
        this.memoryChatService = memoryChatService;
    }

    /**
     * S16 — 동기 대화. 같은 conversationId로 보내면 이전 대화를 기억합니다.
     * S20 실습 미션① — 두 개의 conversationId로 대화가 분리되는지 확인
     * 테스트: POST http://localhost:8080/api/chat/kenneth
     *        Content-Type: text/plain
     *        Body: 제 이름은 Kenneth입니다
     *        → 이어서 같은 URL로 Body: 제 이름이 뭐라고 했죠?   → 기억!
     *        → 다른 ID(POST http://localhost:8080/api/chat/guest)로 같은 질문 → 기억 못 함
     */
    @PostMapping("/{conversationId}")
    public String chat(@PathVariable String conversationId,
                       @RequestBody String message) {
        return memoryChatService.chat(conversationId, message);
    }

    /**
     * S18 — 스트리밍 대화(SSE). 기억을 유지하면서 첫 토큰부터 흘려보냅니다.
     * S19 — 체감 속도는 총 시간이 아니라 첫 토큰까지의 시간(TTFT)이 좌우합니다.
     * 브라우저에서 직접 열거나 curl -N 으로 확인하세요.
     * 테스트: GET http://localhost:8080/api/chat/kenneth/stream?message=제 이름이 뭐라고 했죠?
     * curl : curl -N -G "http://localhost:8080/api/chat/kenneth/stream" --data-urlencode "message=제 이름이 뭐라고 했죠?"
     */
    @GetMapping(value = "/{conversationId}/stream",
            produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<String> stream(@PathVariable String conversationId,
                               @RequestParam String message) {
        return memoryChatService.chatStream(conversationId, message);
    }
}