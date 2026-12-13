package dev.first.myspringai.chap07_rag_expert.service;

import dev.first.myspringai.chap07_rag_expert.dto.Evidence;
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
 *  2) source : 출처에 실제 검색된 문서의 source 메타데이터(파일명)가 들어 있는가 (표기 차이 허용)
 */
@Component
public class EvidenceVerifier {

    /** 경고 메시지에 보여 줄 인용문 최대 길이 */
    private static final int WARNING_QUOTE_LENGTH = 40;

    /** 검증 결과: 통과 여부 + 경고 목록 */
    public record Result(boolean verified, List<String> warnings) {}

    /**
     * LLM이 낸 근거(evidences)를 실제 검색된 문서(retrieved)와 대조한다.
     * @param evidences LLM 판정의 근거 목록 (source + quote)
     * @param retrieved 이번 판정에 실제로 사용된 검색 문서 — "정답지" 역할
     * @return 하나라도 틀리면 verified=false + 경고 목록
     */
    public Result verify(List<Evidence> evidences, List<Document> retrieved) {
        List<String> warnings = new ArrayList<>();   // 발견한 문제를 모두 모아 사람에게 보여 준다

        // ① 근거가 아예 없으면 즉시 실패 — 근거 없는 판단은 추적·감사가 불가능하다
        if (evidences == null || evidences.isEmpty()) {
            warnings.add("근거(evidences)가 비어 있습니다 - 판단의 추적성이 없습니다");
            return new Result(false, warnings);
        }

        // ② 비교 기준 준비 (1) — 검색 문서 원문을 공백 제거해 문서별 목록으로
        //    공백 제거 이유: LLM이 줄바꿈 · 공백만 다르게 인용해도 통과시키기 위함
        //    문서별로 두는 이유: 문서 경계를 넘는 우연한 일치를 막기 위함
        List<String> normalizedDocTexts = retrieved.stream().map(d -> normalize(d.getText())).toList();
        // ② 비교 기준 준비 (2) — 검색 문서들의 실제 출처(source 메타데이터) 집합
        Set<String> sources = retrieved.stream()
                .map(d -> d.getMetadata().get("source"))     // 메타데이터에서 출처 꺼내기
                .filter(Objects::nonNull).map(Object::toString)   // 없는 값 제외, 문자열로
                .collect(Collectors.toSet());                     // 중복 제거 (예: {cloud-instances.txt})

        boolean allValid = true;   // 하나라도 실패하면 false — 단, 끝까지 검사해 경고를 모두 모은다
        // ③ 근거를 하나씩 검사
        for (Evidence e : evidences) {
            // ③-1 인용문이 비어 있으면 실패 (출처만 있고 내용이 없는 근거)
            if (e.quote() == null || e.quote().isBlank()) {
                warnings.add("인용문이 비어 있는 근거가 있습니다: " + e.source());
                allValid = false;
                continue;   // 인용문이 없으니 아래 검사는 의미 없음 → 다음 근거로
            }

            // ③-2 인용문 검사 — 공백 제거한 인용문이 어느 한 문서 원문 안에 "통째로" 있어야 통과
            //      LLM이 지어냈거나, 떨어진 줄을 이어 붙였거나, 요약했다면 여기서 걸린다
            String normalizedQuote = normalize(e.quote());
            if (normalizedDocTexts.stream().noneMatch(doc -> doc.contains(normalizedQuote))) {
                warnings.add("검색된 문서에서 찾을 수 없는 인용문입니다 (환각·이어붙이기 의심): \"%s\""
                        .formatted(truncate(e.quote())));
                allValid = false;
            }

            // ③-3 출처 검사 — 실제 출처(파일명)를 "포함"하면 통과 — 완전 일치만 허용하면
            //  LLM이 "[출처: cloud-instances.txt]"처럼 표기만 달리 써도 실패한다 (내용은 맞는데 HOLD)
            if (e.source() == null || sources.stream().noneMatch(s -> e.source().contains(s))) {
                warnings.add("검색된 문서에 없는 출처입니다: %s (실제 출처: %s)".formatted(e.source(), sources));
                allValid = false;
            }
        }
        // ④ 결과 반환 — RecommendationService가 verified=false면 score를 49 이하로 낮춰 HOLD로 보낸다
        return new Result(allValid, warnings);
    }

    /** 모든 공백 · 줄바꿈 제거 — "- vCPU: 4"와 "-vCPU:4"를 같은 문자열로 비교하기 위함 */
    private static String normalize(String s) {
        return s == null ? "" : s.replaceAll("\\s+", "");
    }

    /** 경고 메시지용 — 긴 인용문은 앞 40자만 보여 준다 */
    private static String truncate(String s) {
        return s.length() <= WARNING_QUOTE_LENGTH ? s : s.substring(0, WARNING_QUOTE_LENGTH) + "...";
    }
}
