package dev.first.myspringai.chap06_rag_evaluation.eval;

import dev.first.myspringai.chap06_rag_evaluation.tuning.TuningService;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 평가 대상 RAG 서비스
 * 슬라이드: S06_RAG품질개선_튜닝과평가 — S10·S11 Evaluator API
 *
 * Advisor 대신 직접 검색하는 이유: 평가에는 "그때 사용된 근거 문서"가 반드시 필요하기 때문.
 * (EvaluationRequest 에 근거 문서를 넘겨야 한다)
 *
 * 검색 범위: chap06 collection 중 현재 운영 청크 크기(rag.active-chunk-size)만.
 * (chap05의 RagService와 Bean 이름이 겹치지 않도록 EvalRagService로 명명)
 *
 * ── 처리 흐름 (ask) ─────────────────────────────────────────
 *   질문 ──① 검색──▶ 근거 청크 topK개 ──② 없으면──▶ "확인할 수 없습니다" 즉시 반환 (LLM 호출 X)
 *                          │
 *                          └─③ 있으면──▶ [근거]+[질문]을 LLM에 전달 → 답변
 *   반환: 답변 + 사용한 근거 목록 + 근거 토큰 근사치  → EvaluationService가 채점에 사용
 *
 * chap05 QuestionAnswerAdvisor는 검색·주입을 내부에서 처리해 근거가 밖으로 안 보인다.
 * 평가하려면 "어떤 근거로 답했는가"를 알아야 하므로 여기서는 검색을 직접 수행한다.
 */
@Service
public class EvalRagService {

    /** 근거가 없을 때의 정해진 답변 — EvaluationService가 이 문구로 "없다" 응답을 판정한다 */
    public static final String NOT_FOUND_ANSWER = "제공된 문서에서 확인할 수 없습니다.";

    private static final String SYSTEM_PROMPT = """
            너는 사내 규정 안내 도우미다.
            아래 [근거]에 있는 내용만 사용해 한국어로 간결하게 답하라.
            근거에 없는 내용은 절대 추측하지 말고
            정확히 "%s"라고만 답하라.""".formatted(NOT_FOUND_ANSWER);

    /** 근거 토큰 근사: 한국어는 대략 2글자 ≈ 1토큰 (실측 대용) */
    private static final int CHARS_PER_TOKEN_APPROX = 2;

    private final ChatClient chatClient;
    private final VectorStore vectorStore;
    private final int topK;
    private final double threshold;
    private final int activeChunkSize;

    public EvalRagService(ChatClient.Builder builder,
                          VectorStore vectorStore,
                          @Value("${rag.top-k:4}") int topK,
                          @Value("${rag.similarity-threshold:0.0}") double threshold,
                          @Value("${rag.active-chunk-size:500}") int activeChunkSize) {
        this.chatClient = builder.build();
        this.vectorStore = vectorStore;
        this.topK = topK;
        this.threshold = threshold;
        this.activeChunkSize = activeChunkSize;
    }

    /** 검색 + 생성. 사용된 근거를 함께 반환한다. */
    public RagResult ask(String question) {
        // ① 검색 — application.properties의 튜닝 값 3개가 여기서 모두 쓰인다
        //    topK / threshold / activeChunkSize
        //    필터: collection=tuning AND chunkSize=500 AND source=company-policy.txt
        //    (튜닝용으로 함께 적재된 계약서 PDF는 평가 대상에서 제외 — 평가 세트가 인사규정 기준이므로)
        FilterExpressionBuilder b = new FilterExpressionBuilder();
        List<Document> docs = vectorStore.similaritySearch(
                SearchRequest.builder()
                        .query(question)
                        .topK(topK)
                        .similarityThreshold(threshold)
                        .filterExpression(b.and(
                                b.and(TuningService.collectionFilter(),
                                        b.eq(TuningService.CHUNK_SIZE_KEY, String.valueOf(activeChunkSize))),
                                b.eq("source", TuningService.SOURCE)).build())
                        .build());

        // ② 근거가 하나도 없으면 (threshold에 모두 걸림) LLM을 부르지 않고 정해진 답변 반환
        //    → 환각 원천 차단 + 비용 0
        if (docs.isEmpty()) {
            return new RagResult(question, NOT_FOUND_ANSWER, List.of(), 0);
        }

        // ③ 근거 청크들을 "---"로 구분해 하나의 문자열로 합친 뒤 프롬프트에 주입
        String context = docs.stream().map(Document::getText).collect(Collectors.joining("\n---\n"));

        String answer = chatClient.prompt()
                .system(SYSTEM_PROMPT)
                .user(u -> u.text("[근거]\n{ctx}\n\n[질문]\n{q}")
                        .param("ctx", context)
                        .param("q", question))
                .call()
                .content();

        // 비용 지표: 근거가 길수록(청크 크게 · topK 크게) 토큰이 늘어난다
        int contextTokensApprox = context.length() / CHARS_PER_TOKEN_APPROX;
        return new RagResult(question, answer, docs, contextTokensApprox);
    }

    /** 질문 · 답변 · 사용된 근거 · 근거 토큰 근사치 */
    public record RagResult(String question, String answer, List<Document> evidences, int contextTokensApprox) {}
}
