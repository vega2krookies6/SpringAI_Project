package dev.first.myspringai.chap03_prompts.controller;

import dev.first.myspringai.chap03_prompts.service.PromptQualityService;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 슬라이드: docs/ppt/S03_Prompt_Engineering.pptx
 * S5 프롬프트가 품질을 결정 · S6 역할 구조
 * — PromptRunner 없이 ChatClient만으로 Before/After 비교 (입문용)
 *
 * 학습 순서
 *  1) 이 클래스 : ChatClient를 직접 호출해 두 프롬프트의 응답을 비교 (구조 이해)
 *  2) PromptQualityController → PromptQualityService → PromptRunner
 *     : 같은 비교를 공통 유틸(PromptRunner)로 호출하고, 토큰 수·로그·DTO까지 추가한 버전
 *
 * 이해를 돕기 위해 Service 없이 Controller 한 곳에 모았습니다.
 */
@RestController
@RequestMapping("/api/s03/simple")
public class SimpleBeforeAfterController {

    /** Before — 막연한 지시 */
    private static final String BEFORE_PROMPT = """
            이 기사 요약해줘

            {article}
            """;

    /** After — 역할 · 형식 · 제약을 명시 */
    private static final String AFTER_PROMPT = """
            당신은 경제 뉴스 에디터입니다.
            아래 기사를 핵심 사실 중심으로
            3개의 불릿, 각 40자 이내로 요약하세요.
            의견이나 전망은 포함하지 마세요.

            기사:
            {article}
            """;

    /** S6 — 역할 규칙 (user에 섞을지, system으로 분리할지 비교) */
    private static final String SPRING_EXPERT_RULE = "당신은 Spring 전문가입니다. 코드 예시와 함께 한국어로 답하세요.";

    private final ChatClient chatClient;

    // 자동 구성된 Builder로 대화 기억이 없는 ChatClient를 만든다
    public SimpleBeforeAfterController(ChatClient.Builder builder) {
        this.chatClient = builder.build();
    }

    /**
     * S5 — 같은 기사, 다른 프롬프트. 문장만 바꿔도 결과가 달라지는지 확인합니다.
     * 테스트: GET http://localhost:8080/api/s03/simple/summary
     *         GET http://localhost:8080/api/s03/simple/summary?article=다른 기사 본문
     */
    @GetMapping("/summary")
    public Map<String, String> summary(@RequestParam(required = false) String article) {
        String text = (article == null) ? PromptQualityService.SAMPLE_ARTICLE : article;

        // 1) Before 프롬프트로 호출
        String beforeAnswer = ask(BEFORE_PROMPT, text);

        // 2) After 프롬프트로 호출
        String afterAnswer = ask(AFTER_PROMPT, text);

        // 3) 나란히 반환 (LinkedHashMap — 넣은 순서대로 JSON 출력)
        Map<String, String> result = new LinkedHashMap<>();
        result.put("beforePrompt", BEFORE_PROMPT);
        result.put("beforeAnswer", beforeAnswer);
        result.put("afterPrompt", AFTER_PROMPT);
        result.put("afterAnswer", afterAnswer);
        return result;
    }

    /**
     * S6 — 같은 규칙·질문을 "user 한 덩어리" vs "system / user 분리"로 비교합니다.
     * (PromptQualityService.roleSeparationAntiPattern()의 입문 버전)
     * 테스트: GET http://localhost:8080/api/s03/simple/role
     *         GET http://localhost:8080/api/s03/simple/role?question=@Transactional의 전파 속성을 설명해 주세요
     */
    @GetMapping("/role")
    public Map<String, String> role(
            @RequestParam(defaultValue = "@Transactional의 전파 속성을 설명해 주세요") String question) {

        // 1) 안티패턴 — 규칙과 사용자 입력을 user 채널 한 덩어리로 전달
        String mixedPrompt = SPRING_EXPERT_RULE + "\n" + question;
        String mixedAnswer = chatClient.prompt()
                .user(mixedPrompt)
                .call()
                .content();

        // 2) 채널 분리 — 규칙은 system, 사용자 입력은 user로만
        String separatedAnswer = chatClient.prompt()
                .system(SPRING_EXPERT_RULE)
                .user(question)
                .call()
                .content();

        // 3) 나란히 반환
        Map<String, String> result = new LinkedHashMap<>();
        result.put("mixedPrompt", "[user] " + mixedPrompt);
        result.put("mixedAnswer", mixedAnswer);
        result.put("separatedPrompt", "[system] " + SPRING_EXPERT_RULE + "\n[user] " + question);
        result.put("separatedAnswer", separatedAnswer);
        return result;
    }

    /** 프롬프트의 {article} 자리에 기사를 넣어 호출하고 응답 텍스트만 꺼낸다 */
    private String ask(String promptTemplate, String article) {
        return chatClient.prompt()
                .user(u -> u.text(promptTemplate).param("article", article))
                .call()
                .content();
    }
}
