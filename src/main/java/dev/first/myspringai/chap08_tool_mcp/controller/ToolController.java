package dev.first.myspringai.chap08_tool_mcp.controller;

import dev.first.myspringai.chap08_tool_mcp.tools.OrderTools;
import dev.first.myspringai.chap08_tool_mcp.tools.WeatherTools;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Tool Calling 실습 API
 * 슬라이드: S08_ToolCalling과MCP — S5 Tool Calling 원리 · S6 등록 · S7·S8 실습 1·2
 *
 * S5: LLM 은 "이 함수를 이 인자로 불러줘"라는 호출 요청만 반환하고, 실행은 우리 앱이 한다.
 *     LLM 호출이 2회 발생한다 (도구 선택 판단 + 최종 답변 생성).
 *
 * 테스트 URL (브라우저에서는 한글 그대로 입력해도 된다)
 *  [실습 1 날씨]   GET http://localhost:8080/api/tool/ask?q=서울 날씨 어때?
 *  [비교]          GET http://localhost:8080/api/tool/ask-notool?q=서울 날씨 어때?
 *  [실습 2 주문]   GET http://localhost:8080/api/tool/ask?q=내 최근 주문 상태 알려줘
 *  [권한 검증]     GET http://localhost:8080/api/tool/ask?q=ORD-7701 주문 상태 알려줘   ← 다른 사용자 주문 → 조회 불가
 *  [입력 검증]     GET http://localhost:8080/api/tool/ask?q=                             ← 400 (LLM 호출 없음)
 *
 *  curl.exe "http://localhost:8080/api/tool/ask?q=%EC%84%9C%EC%9A%B8%20%EB%82%A0%EC%94%A8%20%EC%96%B4%EB%95%8C%3F"
 *  (= q=서울 날씨 어때? 를 URL 인코딩한 값)
 */
@RestController
@RequestMapping("/api/tool")
public class ToolController {

    // S14: 도구 사용을 지시하고, 도구 결과만으로 답하게 한다
    private static final String SYSTEM_PROMPT = """
            너는 친절한 고객 지원 도우미다.
            날씨나 주문 조회가 필요하면 반드시 제공된 도구를 사용해라.
            도구가 반환한 사실만으로 답하고, 추측하지 마라.""";

    private static final String MODE_WITH_TOOLS = "WITH-TOOLS";
    private static final String MODE_NO_TOOLS = "NO-TOOLS";
    private static final String MSG_EMPTY_QUESTION = "질문(q)이 비어 있습니다.";

    private final ChatClient toolChatClient;
    private final ChatClient plainChatClient;

    public ToolController(ChatClient.Builder builder,
                          WeatherTools weatherTools,
                          OrderTools orderTools) {
        // 두 종류의 Tool 을 등록한 ChatClient (S6 등록)
        this.toolChatClient = builder.clone()
                .defaultSystem(SYSTEM_PROMPT)
                .defaultTools(weatherTools, orderTools)
                .build();

        // 비교용 — Tool 없음 (지식 컷오프 때문에 실시간 정보를 모른다)
        this.plainChatClient = builder.clone().build();
    }

    @GetMapping("/ask")
    public ResponseEntity<Map<String, Object>> ask(@RequestParam(defaultValue = "") String q) {
        return answer(toolChatClient, MODE_WITH_TOOLS, q);
    }

    @GetMapping("/ask-notool")
    public ResponseEntity<Map<String, Object>> askWithoutTool(@RequestParam(defaultValue = "") String q) {
        return answer(plainChatClient, MODE_NO_TOOLS, q);
    }

    /** 입력을 검증한 뒤 지정한 ChatClient 로 답변한다. 빈 질문은 LLM 을 호출하지 않고 400 을 반환한다. */
    private ResponseEntity<Map<String, Object>> answer(ChatClient chatClient, String mode, String q) {
        if (q.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", MSG_EMPTY_QUESTION));
        }
        String answer = chatClient.prompt().user(q).call().content();
        return ResponseEntity.ok(Map.of("mode", mode, "question", q, "answer", String.valueOf(answer)));
    }
}
