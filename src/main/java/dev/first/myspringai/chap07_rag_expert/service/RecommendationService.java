package dev.first.myspringai.chap07_rag_expert.service;

import dev.first.myspringai.chap07_rag_expert.dto.ExpertResponse;
import dev.first.myspringai.chap07_rag_expert.dto.Recommendation;
import dev.first.myspringai.chap07_rag_expert.dto.Requirement;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * AI Expert — 구조화 응답 × RAG 결합
 * 슬라이드: S07_RAG응용_추천판단시스템
 *  - S5  Q&A → 판단: 검색 파이프라인은 재사용, 바뀌는 것은 프롬프트와 출력 형식(구조화)
 *  - S8  RecommendationService.recommend() — 검색 + 구조화 프롬프트 + entity 매핑
 *  - S9  설명 가능성 — 근거(출처·인용) 제시
 *  - S10 근거 검증(STEP 3) · HITL(Human-In-The-Loop) · 근거가 약하면 "판단 보류"
 *
 * 흐름:  조건 입력 -> 근거 검색 -> 구조화 판정 -> 근거 검증 -> HITL 라우팅
 *
 * QuestionAnswerAdvisor 를 쓰지 않는 이유:
 *   판단에서는 검색 결과를 프롬프트에 어떻게 넣을지 세밀하게 제어해야 하고,
 *   검색된 문서로 근거를 후검증해야 하기 때문.
 */
@Service
public class RecommendationService {

    private static final Logger log = LoggerFactory.getLogger(RecommendationService.class);

    /** 판단 보류 시 decision 값 (S10) */
    public static final String DECISION_HOLD = "판단 보류";

    /** HITL 라우팅 값 */
    public static final String ROUTE_AUTO_APPROVE = "AUTO_APPROVE";       // 자동 진행
    public static final String ROUTE_REVIEW_REQUIRED = "REVIEW_REQUIRED"; // 담당자 검토 큐
    public static final String ROUTE_HOLD = "HOLD";                       // 판단 보류

    /** 검색 로그에 보여 줄 본문 미리보기 길이 */
    private static final int LOG_PREVIEW_LENGTH = 80;

    private static final String SYSTEM_PROMPT = """
            당신은 클라우드 아키텍트다. 아래 [근거]만을 사용해 인스턴스를 추천하라.

            규칙:
            1. 근거에 없는 인스턴스나 요금을 절대 만들어내지 마라.
            2. [근거]에는 요구사항과 무관한 인스턴스도 함께 포함되어 있을 수 있다.
               그중 요구사항(vCPU, 메모리, 예산, 용도)에 가장 잘 부합하는
               단 하나의 인스턴스를 선택해 그것을 기준으로 판단하라.
               다른 인스턴스가 조건을 충족하지 못한다는 사실은 판단에 영향을 주지 않는다.
            3. 요구사항을 충족하는 인스턴스가 [근거]에 전혀 없으면
               decision 을 "%s"로 하고 score 를 30 이하로 설정하라.
            4. score 는 선택한 인스턴스 하나의 요구사항 충족도(0~100)다.
               - 스펙과 예산을 모두 충족하면 80 이상
               - 일부만 충족하면 50~79
               - 충족하지 못하면 50 미만
            5. evidences 의 quote 는 [근거] 원문에 나온 문장/줄을 한 글자도 바꾸지 않고
               그대로 인용해야 한다. 다음을 절대 하지 마라:
               - 서로 떨어진 여러 줄을 하나로 이어붙이기
               - 중간 줄을 생략한 채 앞뒤 줄만 이어붙이기
               - 원문 문장을 요약하거나 순서를 바꾸기
               근거로 삼고 싶은 사실이 여러 줄에 걸쳐 있다면,
               evidences 배열에 그 줄들을 각각 별도의 항목으로 나눠서 담아라.
            6. evidences 의 source 는 [출처: ...] 안의 파일명만 써라.
               대괄호와 "출처:"는 빼야 한다. (예: [출처: cloud-instances.txt] → cloud-instances.txt)
            7. reason 은 한국어 2~3문장으로 작성하라.""".formatted(DECISION_HOLD);

    private final ChatClient chatClient;
    private final VectorStore vectorStore;
    private final EvidenceVerifier evidenceVerifier;
    private final int topK;
    private final int autoApproveScore;
    private final int reviewRequiredScore;

    public RecommendationService(ChatClient.Builder builder,
                           VectorStore vectorStore,
                           EvidenceVerifier evidenceVerifier,
                           @Value("${expert.top-k:6}") int topK,
                           @Value("${expert.auto-approve-score:80}") int autoApproveScore,
                           @Value("${expert.review-required-score:50}") int reviewRequiredScore) {
        this.chatClient = builder.build();               // 판정용 LLM 클라이언트 (gpt-4o-mini)
        this.vectorStore = vectorStore;                  // pgvector — chap05·06과 같은 테이블 (collection으로 구분)
        this.evidenceVerifier = evidenceVerifier;        // LLM이 낸 근거를 원문과 대조하는 검증기
        this.topK = topK;                                // 근거 개수 6 — 판단에는 비교 대상이 여러 개 필요
        this.autoApproveScore = autoApproveScore;        // 80 이상 → 자동 진행
        this.reviewRequiredScore = reviewRequiredScore;  // 50 이상 → 담당자 검토, 미만 → 보류
    }

    /** 요구사항 → 검색 → 구조화 판정 → 근거 검증 → HITL 라우팅 → 최종 응답 */
    public ExpertResponse recommend(Requirement req) {
        // ---------- 1) 조건을 질의로 만들어 근거 검색 (chap07 collection만) ----------
        // 숫자 조건(vCPU · 메모리)과 용도를 문장으로 바꿔 임베딩 검색에 쓴다
        //  예) "vCPU 4개, 메모리 8 GiB 스펙을 가진 일반 웹 애플리케이션 서버 워크로드용 인스턴스"
        //  ※ 예산(budget)은 질의에 넣지 않는다 — 판정 단계에서 LLM이 비교
        String query = "vCPU %d개, 메모리 %d GiB 스펙을 가진 %s 워크로드용 인스턴스"
                .formatted(req.vcpu(), req.memGb(), req.workload());

        List<Document> docs = vectorStore.similaritySearch(SearchRequest.builder()
                .query(query)                                                         // 위에서 만든 질의문
                .topK(topK)                                                           // 상위 6개 (후보 여러 개를 비교해야 함)
                .filterExpression(ExpertIngestionService.collectionFilter().build())  // collection=expert 만 검색
                .build());

        // 검색 결과 0건 → LLM을 부르지 않고 바로 보류 (적재를 안 한 경우가 대부분)
        if (docs.isEmpty()) {
            return hold("근거 문서를 찾지 못했습니다. 먼저 /api/expert/ingest 를 실행하세요.",
                    List.of("검색 결과 0건"));
        }
        // 어떤 청크가 몇 점으로 검색됐는지 로그 — 판정이 이상할 때 검색 단계부터 확인
        docs.forEach(d -> log.info("검색됨 [{}] score={} : {}",
                d.getMetadata().getOrDefault("source", "unknown"),   // 출처 파일명
                d.getScore(),                                         // 유사도 점수
                preview(d.getText())));                               // 본문 앞 80자

        // ---------- 2) 구조화 응답 + 근거 주입 (S8) ----------
        // 청크마다 "[출처: 파일명]" 이름표를 붙이고 "---"로 구분해 하나의 문자열로 합친다
        //  → LLM이 evidences.source 에 출처를 적을 수 있게 하기 위함 (SYSTEM_PROMPT 규칙 6)
        String context = docs.stream()
                .map(d -> "[출처: %s]\n%s".formatted(
                        d.getMetadata().getOrDefault("source", "unknown"), d.getText()))
                .collect(Collectors.joining("\n\n---\n\n"));

        Recommendation rec;   // LLM 판정 결과 (decision · score · reason · evidences)
        try {
            rec = chatClient.prompt()
                    .system(SYSTEM_PROMPT)                                      // 역할 + 판정 규칙 7개
                    .user(u -> u.text("[요구사항]\n{req}\n\n[근거]\n{ctx}")
                            .param("req", req.describe())                       // 요구사항을 사람이 읽는 문장으로
                            .param("ctx", context))                             // 위에서 합친 근거
                    .call()                                                     // LLM 호출 (1회)
                    .entity(Recommendation.class);   // 구조화 응답으로 바로 매핑 (S02 entity 방식)
        } catch (RuntimeException e) {
            // S10 — 억지 판단보다 판단 보류가 안전하다
            //  (LLM이 JSON 형식을 어겨 Recommendation으로 변환 실패한 경우 등)
            log.warn("판정 응답 파싱 실패: {}", e.getMessage());
            return hold("판정 응답을 해석하지 못했습니다.", List.of("구조화 응답 파싱 실패: " + e.getMessage()));
        }
        // 응답이 비어 있어도 보류
        if (rec == null) {
            return hold("판정 응답이 비어 있습니다.", List.of("구조화 응답이 null"));
        }

        // ---------- 3) 근거 검증 — LLM이 인용·출처를 지어냈는지 (S10 STEP 3) ----------
        // "LLM이 근거라고 한 문장이, 우리가 준 자료 안에 정말 있는가?"를 대조한다
        //  rec.evidences() : LLM이 판정하며 스스로 적어 낸 인용문 · 출처 → 지어냈을 수 있으므로 "검사 대상"
        //  docs            : 유사도 검색을 하여 LLM에 넘겨준 문서 → 대조 기준이 되는 "정답지"
        EvidenceVerifier.Result verification = evidenceVerifier.verify(rec.evidences(), docs);

        // ---------- 4) HITL 라우팅 — 검증 실패 시 보류 구간으로 하향 (S10) ----------
        // 검증 통과 → LLM 점수 그대로
        // 검증 실패 → 점수를 최대 49(= 50 - 1)로 낮춤 → LLM이 80을 줬어도 HOLD로 떨어진다
        int effectiveScore = verification.verified()
                ? rec.score()
                : Math.min(rec.score(), reviewRequiredScore - 1);
        String routing = route(effectiveScore);   // 80↑ AUTO_APPROVE / 50~79 REVIEW_REQUIRED / 50 미만 HOLD

        // 검증기의 경고 목록을 복사하고, 점수를 낮췄다면 그 사실도 경고에 추가 (사람이 이유를 알 수 있게)
        List<String> warnings = new ArrayList<>(verification.warnings());
        if (!verification.verified()) {
            warnings.add("근거 검증 실패로 score 를 하향 조정했습니다 (%d -> %d)"
                    .formatted(rec.score(), effectiveScore));
        }

        // 판정 요약 로그 — 원래 점수 → 최종 점수, 라우팅, 근거 개수, 검증 결과
        log.info("판정: {} (score={} -> {}, routing={}, 근거 {}건, 검증={})",
                rec.decision(), rec.score(), effectiveScore, routing,
                rec.evidences() == null ? 0 : rec.evidences().size(), verification.verified());

        // ---------- 5) 최종 응답 — LLM 판정 + 검증 결과 + 라우팅 ----------
        return new ExpertResponse(
                rec.decision(),            // 추천 인스턴스 (또는 "판단 보류")
                effectiveScore,            // 검증 반영 후 최종 점수
                rec.reason(),              // 사람용 설명 (2~3문장)
                rec.evidences(),           // 근거 목록 (출처 + 인용문)
                verification.verified(),   // 근거 검증 통과 여부
                warnings,                  // 검증 경고 + 점수 하향 안내
                routing);                  // HITL 라우팅 결과
    }

    /** S10 — score 구간에 따른 HITL 라우팅 (임계값은 application.properties expert.*) */
    private String route(int score) {
        if (score >= autoApproveScore) return ROUTE_AUTO_APPROVE;        // 80 이상: 자동 진행
        if (score >= reviewRequiredScore) return ROUTE_REVIEW_REQUIRED;  // 50 ~ 79: 담당자 검토 큐
        return ROUTE_HOLD;                                               // 50 미만: 판단 보류
    }

    /** 판단 보류 응답 — 검색 0건 · 파싱 실패 등 판정 자체를 못 했을 때 (score 0, 근거 없음, HOLD) */
    private ExpertResponse hold(String reason, List<String> warnings) {
        return new ExpertResponse(DECISION_HOLD, 0, reason, List.of(), false, warnings, ROUTE_HOLD);
    }

    /** 로그용 본문 미리보기 — 줄바꿈을 공백으로 바꾸고 앞 80자만 */
    private static String preview(String text) {
        String flat = text.replace("\n", " ");
        return flat.length() <= LOG_PREVIEW_LENGTH ? flat : flat.substring(0, LOG_PREVIEW_LENGTH);
    }
}
