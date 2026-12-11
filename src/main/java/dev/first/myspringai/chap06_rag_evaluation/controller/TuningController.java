package dev.first.myspringai.chap06_rag_evaluation.controller;

import dev.first.myspringai.chap06_rag_evaluation.tuning.TuningService;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 슬라이드: S06_RAG품질개선_튜닝과평가 — S6 청킹 · S7 검색 파라미터
 *
 *  POST /api/tuning/ingest-all   청크 크기별(200/500/1000) 적재
 *  GET  /api/tuning/compare      청크 크기별 검색 결과 비교
 *  GET  /api/tuning/search       검색 파라미터 실험 (topK / threshold / filter)
 *
 * 실습 순서: ingest-all(1회) → compare로 크기별 차이 관찰 → search로 threshold 감 잡기
 *           → 정한 값을 application.properties에 반영 → EvalController로 평가
 * compare · search는 검색만 하므로 LLM 답변 비용이 없다 (질문 임베딩만 발생).
 */
@RestController
@RequestMapping("/api/tuning")
public class TuningController {

    private final TuningService tuningService;

    public TuningController(TuningService tuningService) {
        this.tuningService = tuningService;
    }

    /**
     * S6 — 청크 크기별 적재. 다시 호출하면 이 장의 기존 청크를 지우고 새로 적재한다.
     * ⚠️ 문서를 청크 크기 개수(3)만큼 임베딩한다.
     * 테스트: POST http://localhost:8080/api/tuning/ingest-all
     */
    @PostMapping("/ingest-all")
    public Map<String, Object> ingestAll() {
        return tuningService.ingestAll();
    }

    /**
     * S6 — 같은 질문을 청크 크기별로 검색해 나란히 비교
     * 테스트: GET http://localhost:8080/api/tuning/compare?q=연차 유급휴가는 며칠인가요?&topK=2
     */
    @GetMapping("/compare")
    public Map<String, Object> compare(@RequestParam String q,
                                       @RequestParam(defaultValue = "2") int topK) {
        return tuningService.compare(q, topK);
    }

    /**
     * S7 — 검색 파라미터 실험
     * 테스트: GET http://localhost:8080/api/tuning/search?q=연차&topK=4&threshold=0.5
     *         GET http://localhost:8080/api/tuning/search?q=연차&chunkSize=500&category=인사규정
     */
    @GetMapping("/search")
    public Map<String, Object> search(@RequestParam String q,
                                      @RequestParam(defaultValue = "4") int topK,
                                      @RequestParam(defaultValue = "0.0") double threshold,
                                      @RequestParam(required = false) Integer chunkSize,
                                      @RequestParam(required = false) String category) {
        return tuningService.search(q, topK, threshold, chunkSize, category);
    }
}
