package dev.first.myspringai.chap07_rag_expert.controller;

import dev.first.myspringai.chap07_rag_expert.dto.ExpertResponse;
import dev.first.myspringai.chap07_rag_expert.dto.Requirement;
import dev.first.myspringai.chap07_rag_expert.service.RecommendationService;
import dev.first.myspringai.chap07_rag_expert.service.ExpertIngestionService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

/**
 * 슬라이드: S07_RAG응용_추천판단시스템 — S10 통합 실습 (AI Expert)
 *
 *  POST /api/expert/ingest      인스턴스 스펙·요금 문서 적재          (S10 STEP 1)
 *  POST /api/expert/recommend   구조화 판정 + 근거 검증 + HITL 라우팅  (S10 STEP 2·3)
 */
@RestController
@RequestMapping("/api/expert")
public class ExpertController {

    private final ExpertIngestionService expertIngestionService;
    private final RecommendationService recommendationService;

    public ExpertController(ExpertIngestionService expertIngestionService, RecommendationService recommendationService) {
        this.expertIngestionService = expertIngestionService;
        this.recommendationService = recommendationService;
    }

    /**
     * 도메인 문서 적재. 다시 호출하면 이 장의 기존 청크를 지우고 새로 적재한다.
     * 테스트: POST http://localhost:8080/api/expert/ingest
     */
    @PostMapping("/ingest")
    public Map<String, Object> ingest() {
        return expertIngestionService.ingest();
    }

    /**
     * 요구사항으로 인스턴스를 추천·판정한다.
     * 테스트: POST http://localhost:8080/api/expert/recommend
     *        Content-Type: application/json
     *        Body: {"vcpu": 4, "memGb": 8, "budget": 100, "workload": "일반 웹 애플리케이션 서버"}
     *        → 예산을 30으로 낮추면 판단 보류(HOLD) 쪽으로 가는지 관찰
     * 오류  : vcpu · memGb · budget 이 0 이하이거나 workload 가 비어 있으면 400
     */
    @PostMapping("/recommend")
    public ExpertResponse recommend(@RequestBody Requirement requirement) {
        validate(requirement);
        return recommendationService.recommend(requirement);
    }

    /** 외부 입력 검증 — 잘못된 요청으로 LLM을 호출하지 않는다 */
    private static void validate(Requirement r) {
        if (r == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "요청 본문이 비어 있습니다");
        }
        if (r.vcpu() <= 0 || r.memGb() <= 0 || r.budget() <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "vcpu, memGb, budget 은 1 이상이어야 합니다: " + r);
        }
        if (r.workload() == null || r.workload().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "workload(용도)를 입력하세요");
        }
    }
}
