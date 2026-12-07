package dev.first.myspringai.prompts_chap03.controller;

import dev.first.myspringai.prompts_chap03.dto.BeforeAfterResponse;
import dev.first.myspringai.prompts_chap03.dto.PromptVersionResult;
import dev.first.myspringai.prompts_chap03.service.KoreanPromptService;
import dev.first.myspringai.prompts_chap03.service.PromptQualityService;
import dev.first.myspringai.prompts_chap03.service.PromptVersionLabService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** S16 한국어 Prompt 전략 · S17 실습(V1~V4) */
@RestController
@RequestMapping("/api/s05")
public class KoreanAndLabController {

    private final KoreanPromptService koreanService;
    private final PromptVersionLabService labService;

    public KoreanAndLabController(KoreanPromptService koreanService,
                                  PromptVersionLabService labService) {
        this.koreanService = koreanService;
        this.labService = labService;
    }

    // ── S16 ───────────────────────────────────────────────────

    /**
     * 언어 조합 A/B — "정답은 실험"
     * 테스트: GET http://localhost:8080/api/s05/korean/ab-test?task=MSA 환경에서 분산 트랜잭션을 다루는 방법
     */
    @GetMapping("/korean/ab-test")
    public BeforeAfterResponse abTest(
            @RequestParam(defaultValue = "MSA 환경에서 분산 트랜잭션을 다루는 방법") String task) {
        return koreanService.languageAbTest(task);
    }

    /**
     * 시스템 프롬프트 다이어트 — 길이 = 고정비
     * 테스트: GET http://localhost:8080/api/s05/korean/system-diet?question=배송이 지연되면 보상이 있나요?
     */
    @GetMapping("/korean/system-diet")
    public BeforeAfterResponse systemDiet(
            @RequestParam(defaultValue = "배송이 지연되면 보상이 있나요?") String question) {
        return koreanService.systemPromptDiet(question);
    }

    /**
     * 출력 언어 명시 유무 — "운에 맡기지 말 것"
     * 테스트: GET http://localhost:8080/api/s05/korean/output-language?question=Explain the CAP theorem briefly.
     */
    @GetMapping("/korean/output-language")
    public Map<String, String> outputLanguage(
            @RequestParam(defaultValue = "Explain the CAP theorem briefly.") String question) {
        return koreanService.outputLanguage(question);
    }

    // ── S17 ───────────────────────────────────────────────────

    /**
     * 실습 — 같은 과제, 4개의 Prompt를 각 3회 실행.
     * ⚠️ 기본 4버전 × 3회 = 12회 호출. 토큰 사용량에 유의.
     * 테스트: GET http://localhost:8080/api/s05/lab/prompt-versions?runs=1   (4회 호출 — 먼저 동작 확인용)
     *         GET http://localhost:8080/api/s05/lab/prompt-versions          (기본 runs=3 → 12회 호출)
     */
    @GetMapping("/lab/prompt-versions")
    public PromptVersionResult promptVersions(
            @RequestParam(required = false) String article,
            @RequestParam(defaultValue = "3") int runs) {
        return labService.run(
                article == null ? PromptQualityService.SAMPLE_ARTICLE : article, runs);
    }
}