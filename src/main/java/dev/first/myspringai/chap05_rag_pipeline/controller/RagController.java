package dev.first.myspringai.chap05_rag_pipeline.controller;

import dev.first.myspringai.chap05_rag_pipeline.ingest.IngestionService;
import dev.first.myspringai.chap05_rag_pipeline.query.RagService;
import org.springframework.ai.document.Document;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 슬라이드: S05_RAG파이프라인_구축
 * S5 실습 아키텍처 — 적재 API와 질의 API
 *
 *  POST /api/rag/ingest       텍스트 샘플 문서 적재          (S13·S14)
 *  POST /api/rag/ingest-pdf   PDF 샘플 문서 적재             (S10)
 *  GET  /api/rag/search       유사도 검색만 (LLM 호출 없음)  (S16 STEP 2)
 *  GET  /api/rag/ask          RAG 질의응답                   (S15·S16 STEP 3)
 *  GET  /api/rag/ask-norag    RAG 미적용 답변 — 비교용       (S16 비교)
 */
@RestController
@RequestMapping("/api/rag")
public class RagController {

    /** 검색 결과 미리보기 최대 글자 수 */
    private static final int PREVIEW_LENGTH = 200;

    private final IngestionService ingestionService;
    private final RagService ragService;

    public RagController(IngestionService ingestionService, RagService ragService) {
        this.ingestionService = ingestionService;
        this.ragService = ragService;
    }

    /**
     * 텍스트 샘플 문서(사내 인사규정) 적재. 다시 호출하면 기존 청크를 지우고 새로 적재한다.
     * 테스트: POST http://localhost:8080/api/rag/ingest
     */
    @PostMapping("/ingest")
    public IngestionService.IngestResult ingest() {
        return ingestionService.ingestSample();
    }

    /**
     * PDF 샘플 문서(개발 계약서) 적재. 다시 호출하면 기존 청크를 지우고 새로 적재한다.
     * 테스트: POST http://localhost:8080/api/rag/ingest-pdf
     */
    @PostMapping("/ingest-pdf")
    public IngestionService.IngestResult ingestPdf() {
        return ingestionService.ingestPdf();
    }

    /**
     * LLM 없이 검색만 확인한다 — "RAG가 이상하면 검색부터 본다".
     * 테스트: GET http://localhost:8080/api/rag/search?q=연차
     *         GET http://localhost:8080/api/rag/search?q=계약금액&topK=2&source=sample-contract.pdf
     */
    @GetMapping("/search")
    public List<Map<String, Object>> search(@RequestParam String q,
                                            @RequestParam(required = false) Integer topK,
                                            @RequestParam(required = false) String source) {
        List<Document> results = ragService.search(q, topK, source);
        return results.stream().map(d -> Map.<String, Object>of(
                "source", d.getMetadata().getOrDefault("source", "-"),
                "score", d.getScore() != null ? d.getScore() : 0.0,
                "text", preview(d.getText())
        )).toList();
    }

    /**
     * RAG 질의응답 (QuestionAnswerAdvisor)
     * 테스트: GET
     *  http://localhost:8080/api/rag/ask?q=연차는 며칠인가요?
     *  http://localhost:8080/api/rag/ask?q=유연근무 신청은 매월 몇일까지 신청해야 하나요? 그리고 신규입사자의 재택근무 신청은 언제 부터 할 수 있나요?
     *  http://localhost:8080/api/rag/ask?q=연차휴가는 사용일 며칠 전까지 신청해야 하나요? 그리고 재택근무자의 사무용 의자 구입비는 얼마까지 지원되나요?
     *    (정답: 3일 전 — 제12조④ / 30만원 한도 — 제23조②, company-policy.txt)
     *  http://localhost:8080/api/rag/ask?q=무상 하자보증기간은 얼마인가요? 그리고 갑은 검수 요청을 받은 후 며칠 이내에 결과를 통보해야 하나요?
     *    (정답: 최종검수 완료일로부터 6개월 — 제9조1 / 10영업일 이내 — 제5조2, sample-contract.pdf)
     */
    @GetMapping("/ask")
    public Map<String, Object> ask(@RequestParam String q) {
        return Map.of("mode", "RAG", "question", q, "answer", ragService.ask(q));
    }

    /**
     * 비교용 — RAG 미적용
     * 테스트:
     * GET http://localhost:8080/api/rag/ask-norag?q=연차는 며칠인가요?
     * http://localhost:8080/api/rag/ask-norag?q=유연근무 신청은 매월 몇일까지 신청해야 하나요? 그리고 신규입사자의 재택근무 신청은 언제 부터 할 수 있나요?
     * http://localhost:8080/api/rag/ask-norag?q=연차휴가는 사용일 며칠 전까지 신청해야 하나요? 그리고 재택근무자의 사무용 의자 구입비는 얼마까지 지원되나요?
     * http://localhost:8080/api/rag/ask-norag?q=무상 하자보증기간은 얼마인가요? 그리고 갑은 검수 요청을 받은 후 며칠 이내에 결과를 통보해야 하나요?
     * (문서 고유의 숫자라 일반론으로 답하거나 다른 숫자를 지어낼 가능성이 크다)
     */
    @GetMapping("/ask-norag")
    public Map<String, Object> askWithoutRag(@RequestParam String q) {
        return Map.of("mode", "NO-RAG", "question", q, "answer", ragService.askWithoutRag(q));
    }

    private static String preview(String text) {
        String flat = text.replaceAll("\\s+", " ").trim();
        return flat.length() <= PREVIEW_LENGTH ? flat : flat.substring(0, PREVIEW_LENGTH) + " ...";
    }
}
