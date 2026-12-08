package dev.first.myspringai.chap03_prompts.controller;

import dev.first.myspringai.chap03_prompts.dto.BeforeAfterResponse;
import dev.first.myspringai.chap03_prompts.service.ChainOfThoughtService;
import org.springframework.web.bind.annotation.*;

/** S12 Chain-of-Thought */
@RestController
@RequestMapping("/api/s03/technique")
public class ChainOfThoughtController {

    private final ChainOfThoughtService chainOfThoughtService;

    public ChainOfThoughtController(ChainOfThoughtService chainOfThoughtService) {
        this.chainOfThoughtService = chainOfThoughtService;
    }

    /**
     * CoT 유/무 비교 — 조건 3개 이상이 얽힌 판단
     * 테스트: GET http://localhost:8080/api/s03/technique/cot/compare
     */
    @GetMapping("/cot/compare")
    public BeforeAfterResponse cotCompare(@RequestParam(required = false) String problem) {
        return chainOfThoughtService.compare(
                problem == null ? ChainOfThoughtService.SAMPLE_PROBLEM : problem);
    }
}
