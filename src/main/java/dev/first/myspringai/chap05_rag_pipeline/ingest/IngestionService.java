package dev.first.myspringai.chap05_rag_pipeline.ingest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.TextReader;
import org.springframework.ai.reader.pdf.PagePdfDocumentReader;
import org.springframework.ai.reader.pdf.config.PdfDocumentReaderConfig;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * 슬라이드: S05_RAG파이프라인_구축
 * S13·S14 적재 파이프라인:  Reader -> Splitter -> VectorStore.add()
 *
 *  - S9  TextReader       : 텍스트 파일 로딩
 *  - S10 PDF 함정         : 스캔본은 텍스트가 비어 조용히 실패 → 추출 결과 검증
 *  - S12 메타데이터 설계  : 적재 시점에 넣지 않으면 검색 시점에 쓸 수 없다
 *  - S13 청킹             : TokenTextSplitter
 *
 * 같은 문서를 다시 적재하면 기존 청크를 source 기준으로 먼저 삭제한다 (중복 적재 방지).
 *
 * chap06(튜닝·평가)과 같은 vector_store 테이블을 쓰므로, 모든 청크에 collection = "rag-pipeline"을 붙여
 * 논리적으로 분리한다. 삭제·검색은 항상 이 collection 안에서만 한다.
 */
@Service
public class IngestionService {

    private static final Logger log = LoggerFactory.getLogger(IngestionService.class);

    /** 메타데이터 source 값 — 검색 필터·재적재 삭제의 기준 */
    public static final String SOURCE_POLICY = "company-policy.txt";
    public static final String SOURCE_CONTRACT = "sample-contract.pdf";

    /** 장(chapter)별 데이터 분리 키 — chap06과 같은 테이블을 쓰므로 반드시 필요 */
    public static final String COLLECTION_KEY = "collection";
    public static final String COLLECTION = "rag-pipeline";

    /** 청킹 고정 파라미터 (chunkSize만 application.properties로 조정) */
    private static final int MIN_CHUNK_SIZE_CHARS = 100;
    private static final int MIN_CHUNK_LENGTH_TO_EMBED = 5;
    private static final int MAX_NUM_CHUNKS = 10000;

    private final VectorStore vectorStore;
    private final Resource policyDoc;
    private final Resource contractDoc;
    private final int chunkSize;

    public IngestionService(VectorStore vectorStore,
                            @Value("classpath:docs/company-policy.txt") Resource policyDoc,
                            @Value("classpath:docs/sample-contract.pdf") Resource contractDoc,
                            @Value("${rag.chunk-size:500}") int chunkSize) {
        this.vectorStore = vectorStore;
        this.policyDoc = policyDoc;
        this.contractDoc = contractDoc;
        this.chunkSize = chunkSize;
    }

    /** 텍스트 샘플 문서(사내 인사규정) 적재 — S9 */
    public IngestResult ingestSample() {
        // 1) 로딩 : 파일 1개 = Document 1개
        TextReader reader = new TextReader(policyDoc);
        // S12 메타데이터 설계 — 적재 시점에 넣지 않으면 검색 시점에 쓸 수 없다
        reader.getCustomMetadata().putAll(Map.of(
                "source", SOURCE_POLICY,
                "category", "인사규정",
                "department", "인사팀",
                "updated", "2025-11-01",
                COLLECTION_KEY, COLLECTION
        ));
        List<Document> docs = reader.get();

        // 2) 청킹 → 3) 기존 청크 삭제 후 임베딩 + 저장
        List<Document> chunks = split(docs);
        replace(SOURCE_POLICY, chunks);

        log.info("적재 완료: {} - 원본 {}건 -> 청크 {}건 (chunkSize={})",
                SOURCE_POLICY, docs.size(), chunks.size(), chunkSize);
        return new IngestResult(SOURCE_POLICY, docs.size(), chunks.size(), chunkSize);
    }

    /** PDF 적재 — 페이지 단위 Document + page 메타데이터 자동 부여 (S10) */
    public IngestResult ingestPdf() {
        PagePdfDocumentReader reader = new PagePdfDocumentReader(contractDoc,
                PdfDocumentReaderConfig.builder()
                        .withPagesPerDocument(1)
                        .build());
        List<Document> docs = reader.get();

        // S10 추출 품질 검수 — 스캔본 PDF는 텍스트가 비어 조용히 실패한다
        long emptyPages = docs.stream()
                .filter(d -> d.getText() == null || d.getText().isBlank())
                .count();
        if (emptyPages > 0) {
            log.warn("경고: 텍스트가 비어 있는 페이지 {}건 - 스캔본 PDF일 수 있습니다 (OCR 필요)", emptyPages);
        }

        docs.forEach(d -> {
            d.getMetadata().put("source", SOURCE_CONTRACT);
            d.getMetadata().put(COLLECTION_KEY, COLLECTION);
        });
        List<Document> chunks = split(docs);
        replace(SOURCE_CONTRACT, chunks);

        log.info("PDF 적재 완료: {} - 페이지 {}건 -> 청크 {}건", SOURCE_CONTRACT, docs.size(), chunks.size());
        return new IngestResult(SOURCE_CONTRACT, docs.size(), chunks.size(), chunkSize);
    }

    /**
     * 같은 source의 기존 청크를 지우고 새 청크를 저장한다.
     * S12 — source 메타데이터가 있어야 "문서 단위 재적재·삭제"가 가능하다.
     * 삭제 범위는 이 장의 collection으로 한정한다 (chap06 데이터 보호).
     * add() 내부에서 EmbeddingModel이 호출되어 임베딩과 저장이 함께 일어난다 (S14).
     */
    private void replace(String source, List<Document> chunks) {
        FilterExpressionBuilder b = new FilterExpressionBuilder();
        vectorStore.delete(b.and(b.eq(COLLECTION_KEY, COLLECTION), b.eq("source", source)).build());
        vectorStore.add(chunks);
    }

    /** S13 청킹 — 메타데이터는 청크에 자동 승계된다 */
    private List<Document> split(List<Document> docs) {
        TokenTextSplitter splitter = TokenTextSplitter.builder()
                .withChunkSize(chunkSize)                           // 기본 텍스트 분할 토큰 크기
                .withMinChunkSizeChars(MIN_CHUNK_SIZE_CHARS)        // 최소 문자(Char) 단위 크기
                .withMinChunkLengthToEmbed(MIN_CHUNK_LENGTH_TO_EMBED) // 임베딩할 최소 길이
                .withMaxNumChunks(MAX_NUM_CHUNKS)                   // 최대 생성 가능 Chunk 수
                .withKeepSeparator(true)                            // 구분자(Separator) 유지 여부
                .build();
        return splitter.apply(docs);
    }

    /** 적재 결과 — source · 원본 문서 수 · 청크 수 · 청크 크기 */
    public record IngestResult(String source, int documents, int chunks, int chunkSize) {}
}
