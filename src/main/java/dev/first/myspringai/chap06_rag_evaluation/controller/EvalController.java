package dev.first.myspringai.chap06_rag_evaluation.controller;

import dev.first.myspringai.chap06_rag_evaluation.eval.RagAnswerService;
import dev.first.myspringai.chap06_rag_evaluation.eval.EvaluationService;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 슬라이드: S06_RAG품질개선_튜닝과평가 — S10~S12 Evaluator API · 평가 세트, S14 Before/After 실습
 *
 *  GET  /api/eval/ask   현재 설정으로 질의응답 (근거 개수 · 토큰 근사치 포함)
 *  POST /api/eval/run   평가 세트 전체 실행 -> 리포트
 *
 * 먼저 POST /api/tuning/ingest-all 로 데이터를 적재해야 한다.
 *
 * Before/After 실험 순서
 *   1) 현재 설정으로 /run → Before 리포트 저장
 *   2) application.properties 값 "하나만" 변경 (예: rag.similarity-threshold=0.5) → 앱 재시작
 *   3) /run → After 리포트 → 통과율 · 근거 적중률 · 토큰 · failedIds 비교
 */
@RestController
@RequestMapping("/api/eval")
public class EvalController {

    private final RagAnswerService ragAnswerService;
    private final EvaluationService evaluationService;

    public EvalController(RagAnswerService ragAnswerService, EvaluationService evaluationService) {
        this.ragAnswerService = ragAnswerService;
        this.evaluationService = evaluationService;
    }

    /**
     * 현재 설정(rag.active-chunk-size · top-k · similarity-threshold)으로 질의응답
     * 테스트: GET http://localhost:8080/api/eval/ask?q=연차 유급휴가는 며칠인가요?
     */
    @GetMapping("/ask")
    public Map<String, Object> ask(@RequestParam String q) {
        RagAnswerService.RagAnswer r = ragAnswerService.ask(q);
        return Map.of(
                "question", r.question(),
                "answer", r.answer(),
                "evidenceCount", r.evidences().size(),
                "contextTokensApprox", r.contextTokensApprox());
    }

    /**
     * S14 — 평가 세트(15문항) 전체 실행 후 리포트 반환. 설정을 바꾸기 전(Before)과 후(After)에 각각 실행해 비교한다.
     * ⚠️ LLM 최대 약 27회 호출 (답변 15 + 관련성 판정 최대 12)
     * 테스트: POST http://localhost:8080/api/eval/run
     */
    @PostMapping("/run")
    public EvaluationService.Report runEvaluation() {
        return evaluationService.run();
    }
}
