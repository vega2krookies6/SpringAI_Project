package dev.first.myspringai.chap06_rag_evaluation.eval;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * 평가 세트 모델 (resources/eval/evaluation-set.json 매핑)
 * 슬라이드: S06_RAG품질개선_튜닝과평가 — S12 평가 세트 구성 (일반 60% · 경계 20% · 함정 20% + 기대 근거)
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record EvaluationSet(String description, String document, List<EvalQuestion> questions) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record EvalQuestion(
            String id,
            String type,            // general | boundary | trap
            String question,
            String expectedSource,  // 기대 근거 (trap 은 null)
            boolean answerable      // false 면 "확인할 수 없습니다"가 정답
    ) {}
}