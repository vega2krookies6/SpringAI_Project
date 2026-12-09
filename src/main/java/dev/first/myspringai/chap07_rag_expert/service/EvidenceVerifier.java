package dev.first.myspringai.chap07_rag_expert.service;

import dev.first.myspringai.chap07_rag_expert.domain.Evidence;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 근거 검증기
 * 슬라이드: S07_RAG응용_추천판단시스템 — S10 STEP 3 "evidences가 실제 원문과 일치하는지 확인"
 *
 * LLM이 evidences 를 지어낼 수 있으므로, 반환된 근거를 실제 검색 문서와 대조해 후검증한다.
 *  1) quote  : 인용문 전체가 검색된 문서 원문에 그대로 있는가 (공백 차이만 무시)
 *              → 앞부분만 맞추거나 떨어진 줄을 이어 붙인 인용도 잡아낸다
 *  2) source : 출처가 실제 검색된 문서의 source 메타데이터 중 하나인가
 */
@Component
public class EvidenceVerifier {

    /** 경고 메시지에 보여 줄 인용문 최대 길이 */
    private static final int WARNING_QUOTE_LENGTH = 40;

    /** 검증 결과: 통과 여부 + 경고 목록 */
    public record Result(boolean verified, List<String> warnings) {}

    public Result verify(List<Evidence> evidences, List<Document> retrieved) {
        List<String> warnings = new ArrayList<>();

        if (evidences == null || evidences.isEmpty()) {
            warnings.add("근거(evidences)가 비어 있습니다 - 판단의 추적성이 없습니다");
            return new Result(false, warnings);
        }

        // 공백을 제거한 문서별 원문 (문서 경계를 넘는 우연한 일치를 막기 위해 문서별로 비교)
        List<String> corpus = retrieved.stream().map(d -> normalize(d.getText())).toList();
        Set<String> sources = retrieved.stream()
                .map(d -> d.getMetadata().get("source"))
                .filter(Objects::nonNull).map(Object::toString)
                .collect(Collectors.toSet());

        boolean allValid = true;
        for (Evidence e : evidences) {
            if (e.quote() == null || e.quote().isBlank()) {
                warnings.add("인용문이 비어 있는 근거가 있습니다: " + e.source());
                allValid = false;
                continue;
            }

            String needle = normalize(e.quote());
            if (corpus.stream().noneMatch(doc -> doc.contains(needle))) {
                warnings.add("검색된 문서에서 찾을 수 없는 인용문입니다 (환각·이어붙이기 의심): \"%s\""
                        .formatted(truncate(e.quote())));
                allValid = false;
            }

            if (e.source() == null || !sources.contains(e.source())) {
                warnings.add("검색된 문서에 없는 출처입니다: %s (실제 출처: %s)".formatted(e.source(), sources));
                allValid = false;
            }
        }
        return new Result(allValid, warnings);
    }

    private static String normalize(String s) {
        return s == null ? "" : s.replaceAll("\\s+", "");
    }

    private static String truncate(String s) {
        return s.length() <= WARNING_QUOTE_LENGTH ? s : s.substring(0, WARNING_QUOTE_LENGTH) + "...";
    }
}
