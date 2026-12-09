package dev.first.myspringai.chap05_rag_pipeline.query;

import dev.first.myspringai.chap05_rag_pipeline.ingest.IngestionService;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 슬라이드: S05_RAG파이프라인_구축
 * 질의 흐름 — S15 QuestionAnswerAdvisor · S16 실습(검색 검증 → 질의응답 → RAG 미적용 비교)
 *
 * chap04 MiniRagDemo에서 직접 구현했던 "검색 → 근거 주입 → 생성"을
 * QuestionAnswerAdvisor 하나로 대체한다.
 */
@Service
public class RagService {

    /** RAG 답변 규칙 — 근거 밖 추측 금지, 조항 번호 표기 */
    private static final String RAG_SYSTEM_PROMPT = """
            너는 사내 규정 안내 도우미다.
            제공된 근거 문서의 내용만 사용해 한국어로 간결하게 답하라.
            근거에 없는 내용은 추측하지 말고 "제공된 문서에서 확인할 수 없습니다"라고 답하라.
            답변 끝에 근거가 된 조항 번호를 표기하라.""";

    private final VectorStore vectorStore;
    private final ChatClient ragChatClient;      // QuestionAnswerAdvisor 적용
    private final ChatClient plainChatClient;    // 비교용 (RAG 없음)
    private final int defaultTopK;

    public RagService(VectorStore vectorStore,
                      ChatClient.Builder builder,
                      @Value("${rag.top-k:4}") int defaultTopK) {
        this.vectorStore = vectorStore;
        this.defaultTopK = defaultTopK;

        // S15 — Advisor 하나로 검색 -> 주입 -> 생성이 완성된다
        // 검색 범위를 이 장의 collection으로 한정 (같은 테이블의 chap06 데이터가 섞이지 않도록)
        this.ragChatClient = builder.clone()
                .defaultSystem(RAG_SYSTEM_PROMPT)
                .defaultAdvisors(
                        QuestionAnswerAdvisor.builder(vectorStore)
                                .searchRequest(SearchRequest.builder()
                                        .topK(defaultTopK)
                                        .filterExpression(collectionFilter().build())
                                        .build())
                                .build())
                .build();

        this.plainChatClient = builder.clone().build();
    }

    /**
     * S16 STEP 2 — LLM 없이 유사도 검색만 수행 ("RAG가 이상하면 검색부터 본다").
     *
     * @param q      검색 질의
     * @param topK   결과 개수 (null이면 rag.top-k)
     * @param source 메타데이터 source 필터 (null·공백이면 필터 없음)
     */
    public List<Document> search(String q, Integer topK, String source) {
        FilterExpressionBuilder b = new FilterExpressionBuilder();
        FilterExpressionBuilder.Op filter = collectionFilter();
        if (source != null && !source.isBlank()) {
            // 사용자 입력을 문자열로 이어 붙이지 않고 값으로 전달 — 필터 표현식 인젝션 방지
            filter = b.and(filter, b.eq("source", source));
        }

        return vectorStore.similaritySearch(SearchRequest.builder()
                .query(q)
                .topK(topK != null ? topK : defaultTopK)
                .filterExpression(filter.build())
                .build());
    }

    /** 이 장(chap05)의 데이터만 대상으로 하는 필터 */
    private static FilterExpressionBuilder.Op collectionFilter() {
        return new FilterExpressionBuilder().eq(IngestionService.COLLECTION_KEY, IngestionService.COLLECTION);
    }

    /** S16 STEP 3 — RAG 질의응답 */
    public String ask(String q) {
        return ragChatClient.prompt().user(q).call().content();
    }

    /** S16 비교 — 같은 질문을 RAG 없이 */
    public String askWithoutRag(String q) {
        return plainChatClient.prompt().user(q).call().content();
    }
}
