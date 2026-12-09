package dev.first.myspringai.chap07_rag_expert.domain;

/**
 * 판단의 근거가 된 문서와 인용문
 * 슬라이드: S07_RAG응용_추천판단시스템 — S6 판정 레코드 · S9 설명 가능성 (출처 추적)
 */
public record Evidence(String source, String quote) {}