package dev.first.myspringai.chap03_prompts.controller;

import dev.first.myspringai.chap03_prompts.dto.BeforeAfterResponse;
import dev.first.myspringai.chap03_prompts.service.KoreanPromptService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** S16 한국어 Prompt 전략 */
@RestController
@RequestMapping("/api/s03/korean")
public class KoreanPromptController {

    private final KoreanPromptService koreanPromptService;

    public KoreanPromptController(KoreanPromptService koreanPromptService) {
        this.koreanPromptService = koreanPromptService;
    }

    /**
     * 언어 조합 A/B — "정답은 실험"
     * 테스트: GET http://localhost:8080/api/s03/korean/ab-test?task=MSA 환경에서 분산 트랜잭션을 다루는 방법
     */
    @GetMapping("/ab-test")
    public BeforeAfterResponse abTest(
            @RequestParam(defaultValue = "MSA 환경에서 분산 트랜잭션을 다루는 방법") String task) {
        return koreanPromptService.languageAbTest(task);
    }

    /**
     * 시스템 프롬프트 다이어트 — 길이 = 고정비
     * 테스트: GET http://localhost:8080/api/s03/korean/system-diet?question=배송이 지연되면 보상이 있나요?
     */
    @GetMapping("/system-diet")
    public BeforeAfterResponse systemDiet(
            @RequestParam(defaultValue = "배송이 지연되면 보상이 있나요?") String question) {
        return koreanPromptService.systemPromptDiet(question);
    }

    /**
     * 출력 언어 명시 유무 — "운에 맡기지 말 것"
     * 테스트: GET http://localhost:8080/api/s03/korean/output-language?question=Explain the CAP theorem briefly.
     */
    @GetMapping("/output-language")
    public Map<String, String> outputLanguage(
            @RequestParam(defaultValue = "Explain the CAP theorem briefly.") String question) {
        return koreanPromptService.outputLanguage(question);
    }
}
