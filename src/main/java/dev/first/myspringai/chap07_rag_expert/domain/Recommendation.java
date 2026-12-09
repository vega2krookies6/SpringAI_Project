package dev.first.myspringai.chap07_rag_expert.domain;

import java.util.List;

/**
 * LLM 판정 결과 (구조화 응답 대상)
 * 슬라이드: S07_RAG응용_추천판단시스템 — S6 판정 레코드
 *
 * 필드별 소비자가 다르다:
 *   decision / score  -> 시스템 (자동화 연결)
 *   reason            -> 사람 (설명)
 *   evidences         -> 감사·검증 (추적성)
 */
public record Recommendation(
        String decision,            // 추천 인스턴스명 또는 "판단 보류"
        int score,                  // 적합도 0~100
        String reason,              // 사람이 읽는 판단 근거
        List<Evidence> evidences    // 출처 목록
) {}