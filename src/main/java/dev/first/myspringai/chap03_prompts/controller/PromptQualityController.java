package dev.first.myspringai.chap03_prompts.controller;

import dev.first.myspringai.chap03_prompts.dto.BeforeAfterResponse;
import dev.first.myspringai.chap03_prompts.service.PromptQualityService;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** S5 프롬프트 품질 · S6 역할 구조 · S7 System Prompt 4요소 */
@RestController
@RequestMapping("/api/s03")
public class PromptQualityController {

    private final PromptQualityService service;

    public PromptQualityController(PromptQualityService service) {
        this.service = service;
    }

    /**
     * S5 — Before/After: "이 기사 요약해줘" vs 역할·형식·제약 명시
     * 테스트: GET http://localhost:8080/api/s03/quality/summary
     *         GET http://localhost:8080/api/s03/quality/summary?article=다른 기사 본문
     */
    @GetMapping("/quality/summary")
    public BeforeAfterResponse summary(@RequestParam(required = false) String article) {
        return service.summaryBeforeAfter(
                article == null ? PromptQualityService.SAMPLE_ARTICLE : article);
    }

    /**
     * S6 — 역할 분리(system/user)로 호출
     * 테스트: GET http://localhost:8080/api/s03/role/separated?question=@Transactional의 전파 속성을 설명해 주세요
     */
    @GetMapping("/role/separated")
    public Map<String, String> roleSeparated(
            @RequestParam(defaultValue = "@Transactional의 전파 속성을 설명해 주세요") String question) {
        return Map.of("question", question, "answer", service.roleSeparated(question));
    }

    /**
     * S6 — 안티패턴 비교: 사용자 입력을 system에 섞는 경우
     * 테스트: GET http://localhost:8080/api/s03/role/anti-pattern?question=@Transactional의 전파 속성을 설명해 주세요
     */
    @GetMapping("/role/anti-pattern")
    public BeforeAfterResponse antiPattern(
            @RequestParam(defaultValue = "@Transactional의 전파 속성을 설명해 주세요") String question) {
        return service.roleSeparationAntiPattern(question);
    }

    /**
     * S7 — 4요소(역할·형식·제약·톤) 고객센터 봇
     * 테스트: GET http://localhost:8080/api/s03/system-prompt/customer-center?company=OO쇼핑&question=주문한 상품을 개봉했는데 환불이 되나요?
     */
    @GetMapping("/system-prompt/customer-center")
    public Map<String, String> customerCenter(
            @RequestParam(defaultValue = "OO쇼핑") String company,
            @RequestParam(defaultValue = "주문한 상품을 개봉했는데 환불이 되나요?") String question) {
        return Map.of(
                "company", company,
                "question", question,
                "answer", service.customerCenterBot(company, question));
    }

    /**
     * S7 — 제약(하지 말 것)의 효과: 정책에 없는 질문을 넣어 본다
     * 테스트: GET http://localhost:8080/api/s03/system-prompt/out-of-policy?question=이 회사 주가 전망이 어떤가요?
     */
    @GetMapping("/system-prompt/out-of-policy")
    public Map<String, String> outOfPolicy(
            @RequestParam(defaultValue = "OO쇼핑") String company,
            @RequestParam(defaultValue = "이 회사 주가 전망이 어떤가요?") String question) {
        return Map.of(
                "question", question,
                "answer", service.customerCenterBot(company, question),
                "기대 동작", "'상담원 연결을 도와드리겠습니다'로 답해야 정상");
    }
}