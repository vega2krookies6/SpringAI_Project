package dev.first.myspringai.chap06_rag_evaluation.tuning;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.TextReader;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * 튜닝 실험 서비스
 * 슬라이드: S06_RAG품질개선_튜닝과평가
 *  - S6 튜닝 ① 청킹         : 청크 크기 200 / 500 / 1000 비교
 *  - S7 튜닝 ② 검색 파라미터 : topK · similarityThreshold · 메타데이터 필터
 *
 * 핵심: 청크 크기별로 chunkSize 메타데이터를 부여해 "논리적 컬렉션"을 분리한다.
 *       -> 같은 테이블에 적재하되 필터로 분리 검색하여 공정 비교가 가능하다.
 *
 * chap05와 같은 vector_store 테이블을 쓰므로 모든 청크에 collection = "tuning"을 붙이고,
 * 삭제·검색은 항상 이 collection 안에서만 한다.
 */
@Service
public class TuningService {

    private static final Logger log = LoggerFactory.getLogger(TuningService.class);

    /** 장(chapter)별 데이터 분리 키 — chap05의 collection = "rag-pipeline"과 구분 */
    public static final String COLLECTION_KEY = "collection";
    public static final String COLLECTION = "tuning";
    /** 청크 크기 구분 키 (값은 문자열로 저장: "200", "500", "1000") */
    public static final String CHUNK_SIZE_KEY = "chunkSize";

    private static final String SOURCE = "company-policy.txt";
    private static final String CATEGORY = "인사규정";

    /** 청킹 고정 파라미터 (청크 크기만 실험 대상) */
    private static final int MIN_CHUNK_SIZE_CHARS = 100;
    private static final int MIN_CHUNK_LENGTH_TO_EMBED = 5;
    private static final int MAX_NUM_CHUNKS = 10000;
    private static final int PREVIEW_LENGTH = 160;

    private final VectorStore vectorStore;
    private final Resource policyDoc;
    private final List<Integer> chunkSizes;

    public TuningService(VectorStore vectorStore,
                         @Value("classpath:docs/company-policy.txt") Resource policyDoc,
                         @Value("${rag.chunk-sizes:200,500,1000}") String chunkSizesCsv) {
        this.vectorStore = vectorStore;
        this.policyDoc = policyDoc;
        this.chunkSizes = Arrays.stream(chunkSizesCsv.split(","))
                .map(String::trim).map(Integer::parseInt).toList();
    }

    /**
     * S6 — 청크 크기별로 각각 적재한다 (chunkSize 메타데이터로 구분).
     * 다시 호출하면 이 장의 기존 청크를 모두 지우고 새로 적재한다 (중복 적재 방지).
     */
    public Map<String, Object> ingestAll() {
        vectorStore.delete(collectionFilter().build());

        Map<String, Object> result = new LinkedHashMap<>();
        for (int size : chunkSizes) {
            TextReader reader = new TextReader(policyDoc);
            reader.getCustomMetadata().putAll(Map.of(
                    "source", SOURCE,
                    "category", CATEGORY,
                    CHUNK_SIZE_KEY, String.valueOf(size),   // 실험 구분 키
                    COLLECTION_KEY, COLLECTION
            ));
            List<Document> docs = reader.get();

            List<Document> chunks = TokenTextSplitter.builder()
                    .withChunkSize(size)                                // 기본 텍스트 분할 토큰 크기
                    .withMinChunkSizeChars(MIN_CHUNK_SIZE_CHARS)        // 최소 문자(Char) 단위 크기
                    .withMinChunkLengthToEmbed(MIN_CHUNK_LENGTH_TO_EMBED) // 임베딩할 최소 길이
                    .withMaxNumChunks(MAX_NUM_CHUNKS)                   // 최대 생성 가능 Chunk 수
                    .withKeepSeparator(true)                            // 구분자(Separator) 유지 여부
                    .build()
                    .apply(docs);

            vectorStore.add(chunks);

            double avgLen = chunks.stream().mapToInt(d -> d.getText().length()).average().orElse(0);
            result.put("chunkSize_" + size, Map.of(
                    "chunks", chunks.size(),
                    "avgChars", Math.round(avgLen)));
            log.info("적재 완료 [chunkSize={}] -> {}건 (평균 {}자)", size, chunks.size(), Math.round(avgLen));
        }
        return result;
    }

    /** S6 — 청크 크기별 검색 결과를 나란히 비교한다 */
    public Map<String, Object> compare(String question, int topK) {
        FilterExpressionBuilder b = new FilterExpressionBuilder();
        Map<String, Object> result = new LinkedHashMap<>();
        for (int size : chunkSizes) {
            List<Document> found = vectorStore.similaritySearch(
                    SearchRequest.builder()
                            .query(question)
                            .topK(topK)
                            .filterExpression(b.and(collectionFilter(), b.eq(CHUNK_SIZE_KEY, String.valueOf(size))).build())
                            .build());

            List<Map<String, Object>> hits = found.stream()
                    .map(d -> Map.<String, Object>of(
                            "score", round(d.getScore()),
                            "chars", d.getText().length(),
                            "text", preview(d.getText())))
                    .toList();
            result.put("chunkSize_" + size, hits);
        }
        result.put("_hint", "작은 청크는 정밀하지만 문맥이 끊기고, 큰 청크는 문맥이 온전하나 노이즈가 섞인다");
        return result;
    }

    /** S7 — 검색 파라미터 실험 (topK · threshold · 메타데이터 필터) */
    public Map<String, Object> search(String question, int topK, double threshold,
                                      Integer chunkSize, String category) {
        // 사용자 입력을 문자열로 이어 붙이지 않고 값으로 전달 — 필터 표현식 인젝션 방지
        FilterExpressionBuilder b = new FilterExpressionBuilder();
        FilterExpressionBuilder.Op filter = collectionFilter();
        if (chunkSize != null) {
            filter = b.and(filter, b.eq(CHUNK_SIZE_KEY, String.valueOf(chunkSize)));
        }
        if (category != null && !category.isBlank()) {
            filter = b.and(filter, b.eq("category", category));
        }

        List<Document> found = vectorStore.similaritySearch(SearchRequest.builder()
                .query(question)
                .topK(topK)
                .similarityThreshold(threshold)
                .filterExpression(filter.build())
                .build());

        return Map.of(
                "question", question,
                "params", Map.of("topK", topK, "threshold", threshold,
                        "chunkSize", chunkSize == null ? "-" : chunkSize,
                        "category", category == null ? "-" : category),
                "hitCount", found.size(),
                "hits", found.stream().map(d -> Map.<String, Object>of(
                        "score", round(d.getScore()),
                        "text", preview(d.getText()))).toList());
    }

    /** 이 장(chap06)의 데이터만 대상으로 하는 필터 */
    public static FilterExpressionBuilder.Op collectionFilter() {
        return new FilterExpressionBuilder().eq(COLLECTION_KEY, COLLECTION);
    }

    private static double round(Double score) {
        return score == null ? 0.0 : Math.round(score * 10000) / 10000.0;
    }

    private static String preview(String text) {
        String flat = text.replaceAll("\\s+", " ").trim();
        return flat.length() <= PREVIEW_LENGTH ? flat : flat.substring(0, PREVIEW_LENGTH) + " ...";
    }
}
