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
        // ① 문서 전체를 문자열로 읽고, 빈 줄 기준으로 블록 배열로 나눈다
        //    (cloud-instances.txt 는 인스턴스마다 빈 줄로 구분 → 블록 하나 ≈ 인스턴스 하나)
        String[] blocks = readAsString(specDoc).split(BLOCK_SEPARATOR);

        // ② 보조 분할기 — 블록이 MAX_BLOCK_CHARS(800자)를 넘을 때만 사용 (평소엔 안 씀)
        TokenTextSplitter fallbackSplitter = TokenTextSplitter.builder()
                .withChunkSize(FALLBACK_CHUNK_SIZE)                    // 청크 목표 크기 350 토큰
                .withMinChunkSizeChars(MIN_CHUNK_SIZE_CHARS)           // 100자 이후 문장 경계(. ! ? 줄바꿈)에서 자름
                .withMinChunkLengthToEmbed(MIN_CHUNK_LENGTH_TO_EMBED)  // 5자 미만 조각은 버림
                .withMaxNumChunks(MAX_NUM_CHUNKS)                      // 블록당 최대 청크 수 (안전 상한)
                .withKeepSeparator(true)                               // 줄바꿈 유지 → "- vCPU: 4" 같은 줄 구조 보존
                .build();

        List<Document> chunks = new ArrayList<>();   // 최종 적재할 청크 목록
        String heading = null;   // 직전 한 줄 제목 (예: "■ 범용 인스턴스 (General Purpose)")

        // ③ 블록을 하나씩 처리
        for (String block : blocks) {
            String trimmed = block.strip();          // 앞뒤 공백 · 줄바꿈 제거
            if (trimmed.isEmpty()) continue;         // 빈 블록은 건너뜀

            // ④ 한 줄짜리 블록은 제목 — 단독 청크로 두지 않고 기억해 두었다가 이후 블록에 붙인다
            //    (제목만 있는 청크는 검색에 걸려도 정보가 없음)
            if (!trimmed.contains("\n")) {
                heading = trimmed;
                continue;
            }

            // ⑤ 제목 + 블록 본문을 합쳐 청크 텍스트를 만든다
            //    → "범용"이라는 계열 정보가 [gp-medium] 청크 안에도 들어가 검색 · 판정에 도움
            String text = heading == null ? trimmed : heading + "\n" + trimmed;
            Document blockDoc = new Document(text, metadata());   // 청크마다 새 메타데이터 Map

            // ⑥ 길이에 따라 그대로 넣거나, 너무 길면 보조 분할기로 쪼갠다
            if (text.length() <= MAX_BLOCK_CHARS) {
                chunks.add(blockDoc);                                   // 블록 하나 = 청크 하나
            } else {
                chunks.addAll(fallbackSplitter.apply(List.of(blockDoc))); // 너무 긴 블록만 추가 분할
            }
        }

        // ⑦ 재적재 대비 — 이 장(collection=expert)의 기존 청크만 지우고 새로 넣는다 (다른 장 데이터는 유지)
        vectorStore.delete(collectionFilter().build());
        // ⑧ 임베딩 후 pgvector에 저장 (add 내부에서 EmbeddingModel 호출)
        vectorStore.add(chunks);

        // ⑨ 결과 로그 · 응답 — blocks는 제목 · 빈 블록 포함 원래 개수, chunks는 실제 적재 개수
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

    /**
     * 리소스 전체를 UTF-8 문자열로 읽는다.
     *
     * ── 왜 chap06과 읽는 방식이 다른가? → 청크를 나누는 "기준"이 다르기 때문 ──
     *   chap06 (TuningService) : TextReader → List<Document> → TokenTextSplitter(200/500/1000)
     *     - 목적이 "청크 크기 실험"이라 문서 구조와 무관하게 토큰 수로 기계적으로 자른다
     *     - Reader가 준 Document를 Splitter에 그대로 넘기는 Spring AI 표준 ETL 흐름
     *   chap07 (여기)          : readAsString → split(빈 줄) → 블록마다 new Document
     *     - 판단(추천)에는 인스턴스 하나의 스펙 · 요금 · 용도가 "한 청크에 온전히" 있어야 한다
     *       (토큰 수로 자르면 [gp-medium]의 vCPU와 요금이 다른 청크로 갈라질 수 있음)
     *     - 직접 split 하려면 원문 "문자열"이 필요 → Document 대신 String으로 읽는다
     *     - 너무 긴 블록만 TokenTextSplitter로 추가 분할 (fallback)
     *
     * ── 코드 각 줄의 이유 ──
     *   InputStreamReader(..., UTF_8)   : 한글 문서 — 인코딩 명시. 생략 시 Windows 기본(MS949)으로 깨질 수 있음
     *   FileCopyUtils.copyToString      : Spring 유틸, 스트림 전체를 한 번에 String으로
     *   try-with-resources              : 스트림 자동 close
     *   IOException → IllegalStateException : 검사 예외를 런타임 예외로 감싸 호출부 단순화 + 실패 리소스를 메시지에 남김
     */
    private String readAsString(Resource resource) {
        try (var reader = new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8)) {
            return FileCopyUtils.copyToString(reader);
        } catch (IOException e) {
            throw new IllegalStateException("문서를 읽는 중 오류가 발생했습니다: " + resource, e);
        }
    }
}
