package dev.first.myspringai.chap03_prompts.controller;

import dev.first.myspringai.chap03_prompts.dto.PromptVersionResult;
import dev.first.myspringai.chap03_prompts.service.PromptLabService;
import dev.first.myspringai.chap03_prompts.service.PromptQualityService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** S17 실습 — 같은 과제, 4개의 Prompt(V1~V4) */
@RestController
@RequestMapping("/api/s03/lab")
public class PromptLabController {

    private final PromptLabService promptLabService;

    public PromptLabController(PromptLabService promptLabService) {
        this.promptLabService = promptLabService;
    }

    /**
     * 실습 — 같은 과제, 4개의 Prompt를 각 3회 실행.
     * ⚠️ 기본 4버전 × 3회 = 12회 호출. 토큰 사용량에 유의.
     * 테스트: GET http://localhost:8080/api/s03/lab/prompt-versions?runs=1   (4회 호출 — 먼저 동작 확인용)
     *         GET http://localhost:8080/api/s03/lab/prompt-versions          (기본 runs=3 → 12회 호출)
     */
    @GetMapping("/prompt-versions")
    public PromptVersionResult promptVersions(
            @RequestParam(required = false) String article,
            @RequestParam(defaultValue = "3") int runs) {
        return promptLabService.run(
                article == null ? PromptQualityService.SAMPLE_ARTICLE : article, runs);
    }
}
