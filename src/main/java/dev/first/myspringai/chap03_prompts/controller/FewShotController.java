package dev.first.myspringai.chap03_prompts.controller;

import dev.first.myspringai.chap03_prompts.dto.BeforeAfterResponse;
import dev.first.myspringai.chap03_prompts.service.FewShotService;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** S10·S11 Zero-shot vs Few-shot — 감성 분류 */
@RestController
@RequestMapping("/api/s03/technique")
public class FewShotController {

    private final FewShotService fewShotService;

    public FewShotController(FewShotService fewShotService) {
        this.fewShotService = fewShotService;
    }

    /**
     * Zero-shot — 장황한 응답이 나오는 것을 먼저 확인
     * 테스트: GET http://localhost:8080/api/s03/technique/zero-shot?review=가격 대비 성능은 괜찮은데 배터리가 하루도 못 갑니다
     */
    @GetMapping("/zero-shot")
    public Map<String, String> zeroShot(
            @RequestParam(defaultValue = "가격 대비 성능은 괜찮은데 배터리가 하루도 못 갑니다") String review) {
        return Map.of("review", review, "answer", fewShotService.zeroShot(review));
    }

    /**
     * Few-shot — 한 단어 출력으로 수렴
     * 테스트: GET http://localhost:8080/api/s03/technique/few-shot?review=가격 대비 성능은 괜찮은데 배터리가 하루도 못 갑니다
     */
    @GetMapping("/few-shot")
    public Map<String, String> fewShot(
            @RequestParam(defaultValue = "가격 대비 성능은 괜찮은데 배터리가 하루도 못 갑니다") String review) {
        return Map.of("review", review, "answer", fewShotService.fewShot(review));
    }

    /**
     * 나란히 비교 — "예시가 곧 사양(Spec)"
     * 테스트: GET http://localhost:8080/api/s03/technique/shot/compare?review=가격 대비 성능은 괜찮은데 배터리가 하루도 못 갑니다
     */
    @GetMapping("/shot/compare")
    public BeforeAfterResponse shotCompare(
            @RequestParam(defaultValue = "가격 대비 성능은 괜찮은데 배터리가 하루도 못 갑니다") String review) {
        return fewShotService.compare(review);
    }
}
