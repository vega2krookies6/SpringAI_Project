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
 * 평가에는 "그때 사용된 근거 문서"가 필요하다 (EvaluationRequest 에 근거 문서를 넘겨야 한다).
 *
 * 검색 범위: chap06 collection 중 현재 운영 청크 크기(rag.active-chunk-size)만.
 * 이름의 의미: "RAG로 답을 쓰는 수험생" — EvaluationService(채점관)가 이 답을 채점한다.
 *
 * ── 처리 흐름 (ask) ─────────────────────────────────────────
 *   질문 ──① 검색──▶ 근거 청크 topK개 ──② 없으면──▶ "확인할 수 없습니다" 즉시 반환 (LLM 호출 X)
 *                          │
 *                          └─③ 있으면──▶ [근거]+[질문]을 LLM에 전달 → 답변
 *   반환: 답변 + 사용한 근거 목록 + 근거 토큰 근사치  → EvaluationService가 채점에 사용
 *
 * chap05는 QuestionAnswerAdvisor가 검색 → 근거 주입을 대신 처리했다.
 * 여기서는 같은 일을 직접 처리한다 (검색 → joining → 프롬프트 구성 → LLM 호출).
 * 이유: ① 근거 0건이면 LLM 호출 없이 즉시 반환
 *       ② 근거 · 토큰을 RagAnswer로 바로 반환해 채점에 사용
 *       ③ 검색/생성 단계가 코드에 드러나 "어디서 실패했는가" 평가 로직과 1:1 대응
 */
@Service
public class RagAnswerService {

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

    public RagAnswerService(ChatClient.Builder builder,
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
    public RagAnswer ask(String question) {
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
                                b.eq("source", TuningService.SOURCE_POLICY)).build())
                        .build());

        // ② 근거가 하나도 없으면 (threshold에 모두 걸림) LLM을 부르지 않고 정해진 답변 반환
        //    → 환각 원천 차단 + 비용 0
        if (docs.isEmpty()) {
            return new RagAnswer(question, NOT_FOUND_ANSWER, List.of(), 0);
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

        // contextTokensApprox = LLM에 넘긴 근거(context)의 대략적인 토큰 수 (근거 글자 수 ÷ 2)
        //  - 의미 : 비용 지표. 근거가 길수록(청크 크게 · topK 크게) 값이 커지고 프롬프트 비용도 늘어난다
        //  - 범위 : 근거 부분만 센다 (시스템 프롬프트 · 질문 · [근거] 틀은 제외)
        //  - 정확도: 글자 수 기반 추정값이라 실제 토큰 수와 다르다 → 절대값보다 Before/After "비교"용
        //  - EvaluationService.Report.avgContextTokensApprox (/api/eval/run 응답)는 이 값의 15문항 평균
        int contextTokensApprox = context.length() / CHARS_PER_TOKEN_APPROX;
        return new RagAnswer(question, answer, docs, contextTokensApprox);
    }

    /** 질문 · 답변 · 사용된 근거 · 근거 토큰 근사치 */
    public record RagAnswer(String question,
                            String answer,
                            List<Document> evidences,
                            int contextTokensApprox) {
    }
}
