package dev.first.myspringai.chap01_chatclient;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

import java.util.Map;

/**
 * 슬라이드: S01_SpringAI_시작
 * S20 ChatController — 첫 REST API · S23 스트리밍 처리
 * (S21·S22 옵션은 application.properties, S24 401·429 에러 대응은 실행 환경에서 확인)
 */
@RestController
@RequestMapping("/api")
public class ChatController {
    /** 한국어 응답을 강제하는 System Prompt */
    private static final String KOREAN_SYSTEM_PROMPT = "한국어로 답변하세요";

    private final ChatClient chatClient;

    public ChatController(ChatClient.Builder chatClientBuilder) {
        this.chatClient = chatClientBuilder.build();
    }


    /**
     * S20 — 기본 질의응답 (message 생략 시 기본 질문 사용)
     * 테스트: GET http://localhost:8080/api/chat?message=Spring AI는 무엇입니까?
     */
    @GetMapping("/chat")
    public String generate(@RequestParam(value = "message",
            defaultValue = "Spring AI는 무엇입니까?") String message) {
        //return chatClient.call(message);
        return chatClient.prompt().user(message).call().content();
    }

    /**
     * 슬라이드 외 확장 — 파라미터 바인딩 후 Map(JSON)으로 응답
     * (변수 바인딩은 S03_Prompt_Engineering S8에서 본격적으로 다룸)
     * 테스트: GET http://localhost:8080/api/mapresponse?topic=RAG
     */
    @GetMapping("/mapresponse")
    Map<String,String> chat(@RequestParam String topic) {

        var response = chatClient.prompt()
                .user(u -> u.text("{topic}이란 무엇인지 말해 주세요.").param("topic", topic))
                .call().content();
        return Map.of("answer", response);
    }

    /**
     * 슬라이드 외 확장 — PromptTemplate으로 프롬프트 생성 후 호출
     * (PromptTemplate은 S03_Prompt_Engineering S8에서 본격적으로 다룸)
     * 테스트: GET http://localhost:8080/api/chat-with-prompt?subject=Spring Boot
     */
    @GetMapping("/chat-with-prompt")
    Map<String,String> chatWithPrompt(@RequestParam String subject) {
        PromptTemplate promptTemplate = new PromptTemplate("{subject}은 무엇인가요? ");
        Prompt prompt = promptTemplate.create(Map.of("subject", subject));
        String answer = chatClient.prompt(prompt).call().content();
        return Map.of( "answer", answer);
    }

    /**
     * S23 — SSE 스트리밍 응답 (call() 대신 stream(), 한국어 고정)
     * 테스트: GET http://localhost:8080/api/stream?question=Spring AI의 장점을 알려줘
     * curl : curl.exe -N -G "http://localhost:8080/api/stream" --data-urlencode "question=Spring AI의 장점을 알려줘"
     * 화면 : http://localhost:8080/chat-stream.html (src/main/resources/static/chat-stream.html — call() 과 비교 가능)
     */
    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<String> stream(@RequestParam String question) {
        return chatClient.prompt()
                .system(KOREAN_SYSTEM_PROMPT) // 스트리밍 응답을 한국어로 고정
                .user(question)
                .stream()
                .content();
    }
}