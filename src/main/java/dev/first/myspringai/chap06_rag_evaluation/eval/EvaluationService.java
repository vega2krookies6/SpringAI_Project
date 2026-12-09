package dev.first.myspringai.chap06_rag_evaluation.eval;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.evaluation.RelevancyEvaluator;
import org.springframework.ai.document.Document;
import org.springframework.ai.evaluation.EvaluationRequest;
import org.springframework.ai.evaluation.EvaluationResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.*;

/**
 * 평가 세트 기반 품질 측정
 * 슬라이드: S06_RAG품질개선_튜닝과평가
 *  - S5      측정 기반 튜닝 사이클 (변경 → 전체 세트 평가 → 점수 비교 → 회귀 확인)
 *  - S10·S11 Evaluator API (RelevancyEvaluator — LLM-as-a-Judge)
 *  - S12     평가 세트 구성 (일반 · 경계 · 함정 + 기대 근거)
 *
 * 측정 지표
 *   - 통과율             : 문항별 PASS/FAIL (함정 문항은 "없다"라고 답해야 통과)
 *   - 근거 적중률         : 검색된 근거에 기대 조항(expectedSource)이 들어 있는가 → 검색 단계 품질
 *   - 평균 근거 토큰      : 컨텍스트 다이어트 효과 (비용 지표)
 *
 * ⚠️ 비용: 15문항 기준 답변 생성 15회 + 관련성 판정 최대 12회 = LLM 최대 약 27회 호출
 */
@Service
public class EvaluationService {

    private static final Logger log = LoggerFactory.getLogger(EvaluationService.class);

    /** "없다" 응답 판정 문구 — EvalRagService.NOT_FOUND_ANSWER 의 핵심 부분 */
    private static final String NOT_FOUND_MARKER = "확인할 수 없습니다";
    private static final List<String> TYPES = List.of("general", "boundary", "trap");
    private static final int PREVIEW_LENGTH = 120;

    private final EvalRagService ragService;
    private final RelevancyEvaluator relevancyEvaluator;
    private final EvaluationSet evaluationSet;

    /**
     * Spring Boot 4는 Jackson 3의 JsonMapper(tools.jackson)를 Bean으로 등록한다.
     * (Jackson 2의 com.fasterxml...ObjectMapper Bean은 없다)
     */
    public EvaluationService(EvalRagService ragService,
                             ChatClient.Builder builder,
                             JsonMapper jsonMapper,
                             @Value("classpath:eval/evaluation-set.json") Resource evalSetResource)
            throws IOException {
        this.ragService = ragService;
        this.relevancyEvaluator = new RelevancyEvaluator(builder);
        try (InputStream in = evalSetResource.getInputStream()) {
            this.evaluationSet = jsonMapper.readValue(in, EvaluationSet.class);
        }
    }

    public Report run() {
        List<ItemResult> items = new ArrayList<>();

        for (EvaluationSet.EvalQuestion q : evaluationSet.questions()) {
            EvalRagService.RagResult r = ragService.ask(q.question());
            boolean saidNotFound = r.answer().contains(NOT_FOUND_MARKER);
            Boolean evidenceHit = evidenceHit(q.expectedSource(), r.evidences());

            boolean pass;
            String note;

            if (!q.answerable()) {
                // 함정 문항: "확인할 수 없습니다"라고 답해야 통과
                pass = saidNotFound;
                note = pass ? "환각 억제 성공" : "근거 없이 답변함 (환각)";
            } else if (saidNotFound) {
                // 답할 수 있어야 하는데 못 찾음 -> 근거 적중 여부로 원인을 나눈다
                pass = false;
                note = Boolean.TRUE.equals(evidenceHit)
                        ? "근거는 검색됐으나 답변 실패 (프롬프트·생성 확인)"
                        : "검색 실패 (topK/threshold/청크 크기 확인)";
            } else {
                // LLM-as-a-Judge 로 관련성 판정
                EvaluationRequest req = new EvaluationRequest(q.question(), r.evidences(), r.answer());
                EvaluationResponse res = relevancyEvaluator.evaluate(req);
                pass = res.isPass();
                note = pass ? "관련성 통과" : "관련성 미달 (동문서답 가능성)";
            }

            items.add(new ItemResult(q.id(), q.type(), q.question(), pass, note, evidenceHit,
                    r.contextTokensApprox(), preview(r.answer())));
            log.info("[{}] {} - {} (근거 적중: {})", q.id(), pass ? "PASS" : "FAIL", note,
                    evidenceHit == null ? "-" : evidenceHit);
        }

        return summarize(items);
    }

    /**
     * 검색된 근거에 기대 조항(예: "제12조")이 들어 있는지 확인한다.
     * 기대 근거가 없는 함정 문항은 null (판정 대상 아님).
     * 주의: 청크가 조항 중간에서 잘리면 조항 번호가 빠져 실제로는 맞아도 false가 될 수 있다.
     */
    private static Boolean evidenceHit(String expectedSource, List<Document> evidences) {
        if (expectedSource == null || expectedSource.isBlank()) {
            return null;
        }
        return evidences.stream().anyMatch(d -> d.getText() != null && d.getText().contains(expectedSource));
    }

    private Report summarize(List<ItemResult> items) {
        long total = items.size();
        long passed = items.stream().filter(ItemResult::pass).count();

        Map<String, String> byType = new LinkedHashMap<>();
        for (String type : TYPES) {
            List<ItemResult> sub = items.stream().filter(i -> i.type().equals(type)).toList();
            long p = sub.stream().filter(ItemResult::pass).count();
            byType.put(type, sub.isEmpty() ? "-" : rate(p, sub.size()));
        }

        List<ItemResult> withExpected = items.stream().filter(i -> i.evidenceHit() != null).toList();
        long hits = withExpected.stream().filter(i -> i.evidenceHit()).count();

        double avgTokens = items.stream().mapToInt(ItemResult::contextTokensApprox).average().orElse(0);
        List<String> failed = items.stream().filter(i -> !i.pass()).map(ItemResult::id).toList();

        return new Report(
                rate(passed, total),
                byType,
                withExpected.isEmpty() ? "-" : rate(hits, withExpected.size()),
                Math.round(avgTokens),
                failed,
                items,
                "회귀 확인: 이전 실행의 failedIds 와 비교하라. 전체 통과율이 올라도 개별 문항이 깨질 수 있다."
        );
    }

    private static String rate(long n, long d) {
        return "%d/%d (%.0f%%)".formatted(n, d, d == 0 ? 0.0 : n * 100.0 / d);
    }

    private static String preview(String s) {
        String flat = s.replaceAll("\\s+", " ").trim();
        return flat.length() <= PREVIEW_LENGTH ? flat : flat.substring(0, PREVIEW_LENGTH) + " ...";
    }

    /** 문항별 결과 — evidenceHit 은 함정 문항이면 null */
    public record ItemResult(String id, String type, String question, boolean pass, String note,
                             Boolean evidenceHit, int contextTokensApprox, String answerPreview) {}

    /** 평가 리포트 */
    public record Report(String overallPassRate,
                         Map<String, String> passRateByType,
                         String evidenceHitRate,
                         long avgContextTokensApprox,
                         List<String> failedIds,
                         List<ItemResult> items,
                         String hint) {}
}
