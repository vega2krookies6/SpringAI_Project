package dev.first.myspringai.chap03_prompts.controller;

import dev.first.myspringai.chap03_prompts.service.PromptFileService;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** S9 Prompt 외부 파일 관리 (URL은 S8과 같은 /api/s03/template 아래) */
@RestController
@RequestMapping("/api/s03/template")
public class PromptFileController {

    private final PromptFileService promptFileService;

    public PromptFileController(PromptFileService promptFileService) {
        this.promptFileService = promptFileService;
    }

    /**
     * 현재 로딩된 system.st 원문 확인 — "프롬프트도 리뷰 대상"
     * 테스트: GET http://localhost:8080/api/s03/template/prompt-file   (LLM 호출 없음)
     */
    @GetMapping("/prompt-file")
    public Map<String, String> promptFile() {
        return Map.of("classpath:/prompts/system.st", promptFileService.currentSystemPrompt());
    }

    /**
     * 슬라이드 코드 그대로 — Resource를 system()에 직접 전달 ({service} 미치환)
     * 테스트: GET http://localhost:8080/api/s03/template/chat/raw?question=환불은 며칠 이내에 신청해야 하나요?
     */
    @GetMapping("/chat/raw")
    public Map<String, String> chatRaw(
            @RequestParam(defaultValue = "환불은 며칠 이내에 신청해야 하나요?") String question) {
        return Map.of("answer", promptFileService.ask(question),
                "관찰 포인트", "{service} 자리가 치환되지 않은 채 전달됩니다");
    }

    /**
     * 실전형 — {service} 바인딩 후 전달 (S8 + S9 결합)
     * 테스트: GET http://localhost:8080/api/s03/template/chat?service=OO쇼핑 고객센터&question=환불은 며칠 이내에 신청해야 하나요?
     */
    @GetMapping("/chat")
    public Map<String, String> chat(
            @RequestParam(defaultValue = "OO쇼핑 고객센터") String service,
            @RequestParam(defaultValue = "환불은 며칠 이내에 신청해야 하나요?") String question) {
        return Map.of("service", service, "answer", promptFileService.ask(service, question));
    }
}
