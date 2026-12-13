package dev.first.myspringai.chap06_rag_evaluation.tuning;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.TextReader;
import org.springframework.ai.reader.pdf.PagePdfDocumentReader;
import org.springframework.ai.reader.pdf.config.PdfDocumentReaderConfig;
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
 *
 * ── 한눈에 보기 ─────────────────────────────────────────────
 *  같은 문서 2개(인사규정 txt + 계약서 pdf)를 크기만 바꿔 3벌 잘라 한 테이블에 넣는다.
 *
 *   vector_store 테이블 (chap05 · chap06 공용)
 *    ├─ collection=rag-pipeline                 ← chap05 데이터 (건드리지 않음)
 *    └─ collection=tuning                       ← 이 클래스가 관리
 *         ├─ chunkSize=200  : 잘게 자른 청크들
 *         ├─ chunkSize=500  : 중간 크기 청크들
 *         └─ chunkSize=1000 : 크게 자른 청크들
 *              (각 청크에 category = 인사규정 | 계약서 메타데이터)
 *
 *  PDF는 튜닝 실습 전용이다 — 청크 잘림 · category 필터 효과를 보는 비교 재료.
 *  평가(RagAnswerService)는 source=company-policy.txt만 검색해 Before/After 기준을 흔들지 않는다.
 *
 *  검색할 때 "collection=tuning AND chunkSize=500" 처럼 메타데이터 필터를 걸면
 *  테이블은 하나여도 크기별로 따로 저장한 것처럼 비교할 수 있다.
 *
 *  메서드 ↔ API
 *   ingestAll()  POST /api/tuning/ingest-all  — 크기별 3벌 적재 (임베딩 비용 발생)
 *   compare()    GET  /api/tuning/compare     — 같은 질문을 크기별로 검색해 나란히 비교 (LLM 호출 없음)
 *   search()     GET  /api/tuning/search      — topK · threshold · 필터를 바꿔가며 검색 (LLM 호출 없음)
 */
@Service
public class TuningService {

    private static final Logger log = LoggerFactory.getLogger(TuningService.class);

    /** 장(chapter)별 데이터 분리 키 — chap05의 collection = "rag-pipeline"과 구분 */
    public static final String COLLECTION_KEY = "collection";
    public static final String COLLECTION = "tuning";
    /** 청크 크기 구분 키 (값은 문자열로 저장: "200", "500", "1000") */
    public static final String CHUNK_SIZE_KEY = "chunkSize";

    /** 문서 구분 — 평가(RagAnswerService)는 SOURCE_POLICY(인사규정)만 대상으로 한다 */
    public static final String SOURCE_POLICY = "company-policy.txt";
    private static final String CATEGORY_POLICY = "인사규정";
    /** 튜닝 실습 전용 PDF — 청크 크기 · 카테고리 필터 비교 재료 */
    private static final String SOURCE_CONTRACT = "sample-contract.pdf";
    private static final String CATEGORY_CONTRACT = "계약서";

    /** 청킹 고정 파라미터 (청크 크기만 실험 대상) */
    private static final int MIN_CHUNK_SIZE_CHARS = 100;
    private static final int MIN_CHUNK_LENGTH_TO_EMBED = 5;
    private static final int MAX_NUM_CHUNKS = 10000;
    private static final int PREVIEW_LENGTH = 160;

    private final VectorStore vectorStore;
    private final Resource policyDoc;
    private final Resource contractDoc;
    private final List<Integer> chunkSizes;

    public TuningService(VectorStore vectorStore,
                         @Value("classpath:docs/company-policy.txt") Resource policyDoc,
                         @Value("classpath:docs/sample-contract.pdf") Resource contractDoc,
                         @Value("${rag.chunk-sizes:200,500,1000}") String chunkSizesCsv) {
        this.vectorStore = vectorStore;
        this.policyDoc = policyDoc;
        this.contractDoc = contractDoc;
        this.chunkSizes = Arrays.stream(chunkSizesCsv.split(","))
                .map(String::trim).map(Integer::parseInt).toList();
    }

    /**
     * S6 — 청크 크기별로 각각 적재한다 (chunkSize 메타데이터로 구분).
     * 다시 호출하면 이 장의 기존 청크를 모두 지우고 새로 적재한다 (중복 적재 방지).
     */
    public Map<String, Object> ingestAll() {
        // ① 이전에 적재한 chap06 청크만 삭제 (collection=tuning 조건 → chap05 데이터는 그대로 남음)
        vectorStore.delete(collectionFilter().build());

        Map<String, Object> result = new LinkedHashMap<>();
        // ② 청크 크기 후보(rag.chunk-sizes)마다 "읽기 → 자르기 → 저장"을 반복
        for (int size : chunkSizes) {
            // ②-1 읽기: 텍스트(인사규정) + PDF(계약서)를 읽고, 모든 청크에 물려줄 메타데이터를 지정
            List<Document> docs = new ArrayList<>();
            docs.addAll(readPolicy(size));
            docs.addAll(readContractPdf(size));

            // ②-2 자르기: size 토큰 단위로 분할. 메타데이터는 잘린 청크 각각에 복사된다
            List<Document> chunks = TokenTextSplitter.builder()
                    .withChunkSize(size)                                // 기본 텍스트 분할 토큰 크기
                    .withMinChunkSizeChars(MIN_CHUNK_SIZE_CHARS)        // 최소 문자(Char) 단위 크기
                    .withMinChunkLengthToEmbed(MIN_CHUNK_LENGTH_TO_EMBED) // 임베딩할 최소 길이
                    .withMaxNumChunks(MAX_NUM_CHUNKS)                   // 최대 생성 가능 Chunk 수
                    .withKeepSeparator(true)                            // 구분자(Separator) 유지 여부
                    .build()
                    .apply(docs);

            // ②-3 저장: add() 내부에서 청크마다 임베딩 API를 호출해 벡터로 바꾼 뒤 INSERT
            vectorStore.add(chunks);

            // ③ 결과 요약 — 크기가 클수록 청크 개수는 줄고 평균 글자 수는 늘어나는 것을 확인
            double avgLen = chunks.stream().mapToInt(d -> d.getText().length()).average().orElse(0);
            long policyCount = chunks.stream().filter(d -> SOURCE_POLICY.equals(d.getMetadata().get("source"))).count();
            result.put("chunkSize_" + size, Map.of(
                    "chunks", chunks.size(),
                    "policyChunks", policyCount,
                    "contractChunks", chunks.size() - policyCount,
                    "avgChars", Math.round(avgLen)));
            log.info("적재 완료 [chunkSize={}] -> {}건 (인사규정 {} / 계약서 {}, 평균 {}자)",
                    size, chunks.size(), policyCount, chunks.size() - policyCount, Math.round(avgLen));
        }
        return result;
    }

    /** 텍스트 문서(인사규정) 읽기 — 문서 전체가 Document 1개 */
    private List<Document> readPolicy(int size) {
        TextReader reader = new TextReader(policyDoc);
        reader.getCustomMetadata().putAll(metadata(SOURCE_POLICY, CATEGORY_POLICY, size));
        return reader.get();
    }

    /**
     * PDF 문서(계약서) 읽기 — 페이지마다 Document 1개 (chap05와 같은 방식).
     * 튜닝 실습 전용: 청크 크기 · 카테고리 필터 비교 재료로만 쓰고, 평가(RagAnswerService)에서는 제외한다.
     */
    private List<Document> readContractPdf(int size) {
        PagePdfDocumentReader reader = new PagePdfDocumentReader(contractDoc,
                PdfDocumentReaderConfig.builder().withPagesPerDocument(1).build());
        List<Document> pages = reader.get();
        // page_number 등 PDF 리더가 붙인 메타데이터는 유지하고, 실험용 메타데이터만 추가
        pages.forEach(d -> d.getMetadata().putAll(metadata(SOURCE_CONTRACT, CATEGORY_CONTRACT, size)));
        return pages;
    }

    /** 모든 청크에 공통으로 붙이는 메타데이터 (문서 구분 · 실험 구분 · 장 구분) */
    private static Map<String, Object> metadata(String source, String category, int size) {
        return Map.of(
                "source", source,
                "category", category,
                CHUNK_SIZE_KEY, String.valueOf(size),   // 실험 구분 키
                COLLECTION_KEY, COLLECTION);
    }

    /**
     * S6 — 청크 크기별 검색 결과를 나란히 비교한다.
     * 같은 질문을 크기마다 한 번씩 검색한다 (질문 임베딩만 발생, LLM 답변 생성은 없음).
     * 결과의 score(유사도)와 text를 보고 "어느 크기가 정답 조항을 온전히 담는가"를 판단한다.
     */
    public Map<String, Object> compare(String question, int topK, String category) {
        FilterExpressionBuilder b = new FilterExpressionBuilder();
        Map<String, Object> result = new LinkedHashMap<>();
        for (int size : chunkSizes) {
            // 필터: collection=tuning AND chunkSize=size [AND category=...] → 해당 크기의 청크 중에서만 검색
            FilterExpressionBuilder.Op filter = b.and(collectionFilter(), b.eq(CHUNK_SIZE_KEY, String.valueOf(size)));
            if (category != null && !category.isBlank()) {
                filter = b.and(filter, b.eq("category", category));
            }
            List<Document> found = vectorStore.similaritySearch(
                    SearchRequest.builder()
                            .query(question)
                            .topK(topK)
                            .filterExpression(filter.build())
                            .build());

            List<Map<String, Object>> hits = found.stream()
                    .map(d -> Map.<String, Object>of(
                            "category", d.getMetadata().getOrDefault("category", "-"),
                            "score", round(d.getScore()),
                            "chars", d.getText().length(),
                            "text", preview(d.getText())))
                    .toList();
            result.put("chunkSize_" + size, hits);
        }
        result.put("_hint", "작은 청크는 정밀하지만 문맥이 끊기고, 큰 청크는 문맥이 온전하나 노이즈가 섞인다");
        return result;
    }

    /**
     * S7 — 검색 파라미터 실험 (topK · threshold · 메타데이터 필터)
     *
     *   topK       : 유사도 상위 몇 개까지 가져올지 (많을수록 근거 ↑, 노이즈·토큰 ↑)
     *   threshold  : 유사도가 이 값 미만이면 topK 안이어도 버림 (0.0 = 버리지 않음)
     *   chunkSize  : 특정 크기 청크만 검색 (생략하면 3벌 모두 섞여서 검색됨)
     *   category   : 메타데이터 필터 예시 — 문서 종류로 검색 범위를 좁힘
     *
     * hitCount가 topK보다 작다면 threshold에 걸려 버려진 것이다.
     */
    public Map<String, Object> search(String question, int topK, double threshold,
                                      Integer chunkSize, String category) {
        // 사용자 입력을 문자열로 이어 붙이지 않고 값으로 전달 — 필터 표현식 인젝션 방지
        FilterExpressionBuilder b = new FilterExpressionBuilder();
        // 기본 조건(collection=tuning)에 선택 조건을 AND로 하나씩 덧붙인다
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
                        "category", d.getMetadata().getOrDefault("category", "-"),   // 어느 문서에서 왔는지
                        "score", round(d.getScore()),
                        "text", preview(d.getText()))).toList());
    }

    /**
     * 이 장(chap06)의 데이터만 대상으로 하는 필터 (collection == "tuning").
     * 삭제·검색 모두 이 조건을 기본으로 깔아 chap05 데이터와 섞이지 않게 한다.
     * RagAnswerService에서도 재사용하므로 public static.
     */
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
