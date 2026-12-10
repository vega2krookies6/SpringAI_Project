package dev.first.myspringai.chap03_prompts.controller;

import dev.first.myspringai.chap03_prompts.service.PromptTemplateService;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** S8 PromptTemplate 변수 바인딩 */
@RestController
@RequestMapping("/api/s03/template")
public class PromptTemplateController {

    private final PromptTemplateService promptTemplateService;

    public PromptTemplateController(PromptTemplateService promptTemplateService) {
        this.promptTemplateService = promptTemplateService;
    }

    /**
     * 대비용 — 문자열 연결(+) 방식
     * 테스트: GET http://localhost:8080/api/s03/template/travel/concat?role=여행 전문가&format=번호 목록 3개&question=가을에 가기 좋은 국내 여행지를 추천해 주세요
     */
    @GetMapping("/travel/concat")
    public Map<String, String> travelConcat(
            @RequestParam(defaultValue = "여행 전문가") String role,
            @RequestParam(defaultValue = "번호 목록 3개") String format,
            @RequestParam(defaultValue = "가을에 가기 좋은 국내 여행지를 추천해 주세요") String question) {
        return Map.of("answer", promptTemplateService.askByConcat(role, format, question));
    }

    /**
     * 슬라이드 코드 그대로 — 여행 전문가 · 번호 목록 3개
     * 테스트: GET http://localhost:8080/api/s03/template/travel?question=가을에 가기 좋은 국내 여행지를 추천해 주세요
     */
    @GetMapping("/travel")
    public Map<String, String> travel(
            @RequestParam(defaultValue = "가을에 가기 좋은 국내 여행지를 추천해 주세요") String question) {
        return Map.of("question", question, "answer", promptTemplateService.askByTemplate(question));
    }

    /**
     * 템플릿 재사용 — 역할·형식만 바꿔 다른 도메인에 적용
     * 테스트: GET http://localhost:8080/api/s03/template/travel/custom?role=요리 연구가&format=표 형식&question=1인 가구를 위한 간단한 저녁 메뉴를 알려주세요
     */
    @GetMapping("/travel/custom")
    public Map<String, String> travelCustom(
            @RequestParam(defaultValue = "요리 연구가") String role,
            @RequestParam(defaultValue = "표 형식") String format,
            @RequestParam(defaultValue = "1인 가구를 위한 간단한 저녁 메뉴를 알려주세요") String question) {
        return Map.of("answer", promptTemplateService.askByTemplateCustom(role, format, question));
    }
}
