package dev.first.myspringai.chap07_rag_expert.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.util.FileCopyUtils;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * 도메인 문서(인스턴스 스펙·요금) 적재
 * 슬라이드: S07_RAG응용_추천판단시스템 — S10 STEP 1 도메인 문서 적재
 *
 * 청킹 전략: 토큰 수 고정 분할 대신 문서의 논리적 구조(빈 줄)를 경계로 쓴다.
 *   → 한 인스턴스의 스펙·요금·용도가 잘리지 않고 한 청크에 온전히 담긴다.
 *   → "■ 범용 인스턴스" 같은 한 줄짜리 제목은 단독 청크로 두지 않고 다음 블록 앞에 붙인다.
 *     (정보 없는 청크가 검색 자리를 차지하지 않고, 계열 정보도 청크에 함께 남는다)
 *
 * chap05·06과 같은 vector_store 테이블을 쓰므로 모든 청크에 collection = "expert"를 붙이고,
 * 재적재 시 이 collection만 지운다. (chap05 IngestionService와 Bean 이름이 겹치지 않도록 Expert 접두어)
 */
@Service
public class ExpertIngestionService {

    private static final Logger log = LoggerFactory.getLogger(ExpertIngestionService.class);

    /** 장(chapter)별 데이터 분리 키 — 검색 필터와 재적재 삭제의 기준 */
    public static final String COLLECTION_KEY = "collection";
    public static final String COLLECTION = "expert";

    private static final String SOURCE = "cloud-instances.txt";
    private static final String CATEGORY = "인프라스펙";
    private static final String UPDATED = "2025-11-01";

    /** 이 길이(문자 수)를 넘는 블록만 TokenTextSplitter 로 추가 분할한다 */
    private static final int MAX_BLOCK_CHARS = 800;

    /** 블록이 너무 클 때만 쓰는 보조 분할 파라미터 */
    private static final int FALLBACK_CHUNK_SIZE = 350;
    private static final int MIN_CHUNK_SIZE_CHARS = 100;
    private static final int MIN_CHUNK_LENGTH_TO_EMBED = 5;
    private static final int MAX_NUM_CHUNKS = 10000;

    /** 빈 줄(공백만 있는 줄 포함) — 블록 경계 */
    private static final String BLOCK_SEPARATOR = "\\r?\\n\\s*\\r?\\n+";

    private final VectorStore vectorStore;
    private final Resource specDoc;

    public ExpertIngestionService(VectorStore vectorStore,
                                  @Value("classpath:docs/cloud-instances.txt") Resource specDoc) {
        this.vectorStore = vectorStore;
        this.specDoc = specDoc;
    }

    /** 문서를 블록 단위로 적재한다. 다시 호출하면 이 장의 기존 청크를 지우고 새로 적재한다. */
    public Map<String, Object> ingest() {
        String[] blocks = readAsString(specDoc).split(BLOCK_SEPARATOR);

        TokenTextSplitter fallbackSplitter = TokenTextSplitter.builder()
                .withChunkSize(FALLBACK_CHUNK_SIZE)
                .withMinChunkSizeChars(MIN_CHUNK_SIZE_CHARS)
                .withMinChunkLengthToEmbed(MIN_CHUNK_LENGTH_TO_EMBED)
                .withMaxNumChunks(MAX_NUM_CHUNKS)
                .withKeepSeparator(true)
                .build();

        List<Document> chunks = new ArrayList<>();
        String heading = null;   // 직전 한 줄 제목 (예: "■ 범용 인스턴스 (General Purpose)")

        for (String block : blocks) {
            String trimmed = block.strip();
            if (trimmed.isEmpty()) continue;

            // 한 줄짜리 블록은 제목 — 단독 청크로 두지 않고 이후 블록에 붙인다
            if (!trimmed.contains("\n")) {
                heading = trimmed;
                continue;
            }

            String text = heading == null ? trimmed : heading + "\n" + trimmed;
            Document blockDoc = new Document(text, metadata());

            if (text.length() <= MAX_BLOCK_CHARS) {
                chunks.add(blockDoc);                                   // 블록 하나 = 청크 하나
            } else {
                chunks.addAll(fallbackSplitter.apply(List.of(blockDoc))); // 너무 긴 블록만 추가 분할
            }
        }

        vectorStore.delete(collectionFilter().build());
        vectorStore.add(chunks);

        log.info("적재 완료: {} - 블록 {}건 -> 청크 {}건", SOURCE, blocks.length, chunks.size());
        return Map.of("source", SOURCE, "blocks", blocks.length, "chunks", chunks.size());
    }

    /** 이 장(chap07)의 데이터만 대상으로 하는 필터 */
    public static FilterExpressionBuilder.Op collectionFilter() {
        return new FilterExpressionBuilder().eq(COLLECTION_KEY, COLLECTION);
    }

    /** 청크마다 새 Map을 만든다 (Document 간 메타데이터 공유 방지) */
    private Map<String, Object> metadata() {
        Map<String, Object> m = new HashMap<>();
        m.put("source", SOURCE);
        m.put("category", CATEGORY);
        m.put("updated", UPDATED);
        m.put(COLLECTION_KEY, COLLECTION);
        return m;
    }

    private String readAsString(Resource resource) {
        try (var reader = new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8)) {
            return FileCopyUtils.copyToString(reader);
        } catch (IOException e) {
            throw new IllegalStateException("문서를 읽는 중 오류가 발생했습니다: " + resource, e);
        }
    }
}
