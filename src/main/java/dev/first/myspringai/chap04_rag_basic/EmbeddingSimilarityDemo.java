package dev.first.myspringai.chap04_rag_basic;

import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 데모 (1) 임베딩 유사도
 * S10·S11 Embedding이란 — "고양이 / 강아지 / 동물 / 자동차" 예시를 실제 수치로 확인한다.
 *
 * 슬라이드의 예시값(0.86 / 0.79 / 0.21)과 비교하며
 * "절대값이 아니라 순위와 격차가 의미 있다"는 감각을 잡는 것이 목적.
 */
@Component
public class EmbeddingSimilarityDemo {

    /** 질의 문장 */
    private static final String QUERY = "고양이";

    /** 비교 대상 — 의미가 가까운 것부터 무관한 것까지 */
    private static final List<String> CANDIDATES = List.of(
            "강아지", "동물", "반려묘를 키우는 법", "자동차", "주식 투자 전략");

    private final EmbeddingModel embeddingModel;

    public EmbeddingSimilarityDemo(EmbeddingModel embeddingModel) {
        this.embeddingModel = embeddingModel;
    }

    public void run() {
        System.out.println("=== 데모 (1) 임베딩 유사도 ===\n");

        // 질의 + 비교 대상을 한 번의 API 호출로 임베딩 (결과는 입력 순서와 같다)
        List<String> texts = new ArrayList<>();
        texts.add(QUERY);
        texts.addAll(CANDIDATES);
        List<float[]> vectors = embeddingModel.embed(texts);

        float[] queryVector = vectors.get(0);
        System.out.printf("질의: \"%s\"  (임베딩 차원 = %d)%n%n", QUERY, queryVector.length);
        System.out.printf("%-22s %12s   %s%n", "비교 대상", "코사인유사도", "막대");
        System.out.println("-".repeat(66));

        for (int i = 0; i < CANDIDATES.size(); i++) {
            double sim = cosineSimilarity(queryVector, vectors.get(i + 1));
            System.out.printf("%-22s %12.4f   %s%n", CANDIDATES.get(i), sim, bar(sim));
        }

        System.out.println("""

                [관찰 포인트]
                  1) 단어가 완전히 달라도 의미가 가까우면 유사도가 높다  (고양이 vs 강아지)
                  2) 무관한 주제는 확연히 낮다                          (고양이 vs 주식)
                  3) 절대값은 모델마다 다르다 - 중요한 것은 '순위와 격차'
                     -> S06(RAG 품질 개선)에서 similarityThreshold 를 자기 데이터로 캘리브레이션해야 하는 이유
                """);
    }

    /** 코사인 유사도 = (A dot B) / (|A| * |B|) */
    static double cosineSimilarity(float[] a, float[] b) {
        double dot = 0, na = 0, nb = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        return dot / (Math.sqrt(na) * Math.sqrt(nb));
    }

    private static String bar(double sim) {
        int n = (int) Math.round(Math.max(0, sim) * 40);
        return "#".repeat(n);
    }
}
