package dev.first.myspringai.chap03_prompts.controller;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/**
 * 슬라이드: S03_Prompt_Engineering
 * S5 프롬프트가 품질을 결정
 * — PromptCaller 없이 ChatClient만으로 Before/After 비교 (입문용)
 *
 * 학습 순서
 *  1) 이 클래스 : ChatClient를 직접 호출해 두 프롬프트의 응답을 비교 (구조 이해)
 *  2) PromptQualityController → PromptQualityService → PromptCaller
 *     : 같은 비교를 공통 유틸(PromptCaller)로 호출하고, 토큰 수·로그·DTO까지 추가한 버전
 *
 * 이해를 돕기 위해 Service 없이 Controller 한 곳에 모았습니다.
 */
@RestController
@RequestMapping("/api/s03/simple")
public class SimpleBeforeAfterController {

    /**
     * article 파라미터를 생략했을 때 쓰는 기본 기사 (실습용 가상 기사 — 수치는 실제와 무관)
     * 단독 실행 컨트롤러이므로 Service의 기사를 참조하지 않고 여기에 둔다.
     * 사실 문장 사이에 전망·의견 문장을 섞어 두어, After에서 이 문장들이 빠지는지 관찰한다.
     */
    private static final String SAMPLE_ARTICLE = """
            통계청은 11월 소비자물가가 1년 전보다 2.1% 올랐다고 발표했다. 3개월 만에 2%대로 올라섰다.
            국제 유가 상승으로 석유류 가격이 4.5% 올랐고, 배추와 사과 등 농산물 가격도 6.2% 뛰었다.
            한 시장 분석가는 "체감 물가는 지표보다 훨씬 높다"며 서민 부담이 커질 것이라고 우려했다.
            반면 외식을 포함한 개인서비스 물가 상승률은 2.8%로 전달보다 낮아졌다.
            정부는 이달 말 종료 예정이던 유류세 인하 조치를 두 달 연장하기로 했다.
            일각에서는 유류세 인하가 세수 부족을 키우는 미봉책이라는 비판도 나온다.
            전문가들은 연말 물가가 2% 초반에서 안정될 것으로 내다봤지만, 환율이 오르면 다시 상승 압력이 커질 수 있다고 지적했다.
            """;

    /** Before — 막연한 지시 (역할 · 형식 · 제약 없음) */
    private static final String BEFORE_PROMPT = """
            이 기사 요약해줘

            {article}
            """;

    /** After — 역할 · 형식 · 제약을 명시 */
    private static final String AFTER_PROMPT = """
            당신은 경제 뉴스 에디터입니다.
            아래 기사를 핵심 사실(수치) 중심으로 요약하세요.

            [형식]
            - 정확히 3개의 불릿, 각 줄은 "- "로 시작
            - 각 불릿은 40자 이내
            - 불릿 외의 문장(제목 · 서론 · 맺음말)은 쓰지 마세요

            [제약]
            - 의견 · 전망 · 평가 · 인용문은 포함하지 마세요
            - 기사에 없는 내용은 추가하지 마세요

            기사:
            {article}
            """;

    /** After의 불릿 길이 제한 (차이 요약에서 준수 여부 확인용) */
    private static final int MAX_BULLET_LENGTH = 40;

    /** GET 쿼리 파라미터로 받는 기사 최대 길이 (URL 길이 · 비용 보호) */
    private static final int MAX_ARTICLE_LENGTH = 3000;

    /** 의견 · 전망 문장에 자주 나오는 표현 — 포함되면 "의견·전망 포함"으로 판정 (단순 키워드 검사) */
    private static final List<String> OPINION_WORDS =
            List.of("전망", "내다봤", "우려", "지적", "비판", "예상", "분석가", "\"");

    private final ChatClient chatClient;

    // 자동 구성된 Builder로 대화 기억이 없는 ChatClient를 만든다
    public SimpleBeforeAfterController(ChatClient.Builder builder) {
        this.chatClient = builder.build();
    }

    /**
     * S5 — 같은 기사, 다른 프롬프트. 문장만 바꿔도 결과가 달라지는지 확인합니다.
     * before / after 를 블록으로 나누고, differences 에 차이를 수치로 요약합니다.
     * 테스트: GET http://localhost:8080/api/s03/simple/summary
     *         GET http://localhost:8080/api/s03/simple/summary?article=다른 기사 본문
     */
    @GetMapping("/summary")
    public SummaryComparison summary(@RequestParam(required = false) String article) {
        String text = (article == null) ? SAMPLE_ARTICLE : article;

        // 외부 입력 검증 — 빈 기사 · 너무 긴 기사는 LLM을 호출하지 않고 400
        if (text.isBlank() || text.length() > MAX_ARTICLE_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "article은 1~" + MAX_ARTICLE_LENGTH + "자여야 합니다.");
        }

        // 1) Before 프롬프트로 호출
        SummaryCase before = SummaryCase.of(" BEFORE — 막연한 지시", BEFORE_PROMPT, ask(BEFORE_PROMPT, text));

        // 2) After 프롬프트로 호출
        SummaryCase after = SummaryCase.of(" AFTER — 역할 · 형식 · 제약 명시", AFTER_PROMPT, ask(AFTER_PROMPT, text));

        // 3) before / after 블록과 차이 요약을 함께 반환
        return new SummaryComparison(before, after, differences(before, after));
    }

    /** 한 쪽 프롬프트 · 응답 (before 또는 after) */
    public record SummaryCase(
            String label,              // 어떤 방식인지
            List<String> prompt,       // 프롬프트 원문 (줄 단위, {article} 치환 전)
            int answerLength,          // 응답 글자 수
            int lineCount,             // 응답 줄 수 (빈 줄 제외)
            int bulletCount,           // 불릿("-", "•", "*", "1.") 줄 수
            int maxLineLength,         // 가장 긴 줄의 글자 수
            boolean containsOpinion,   // 의견 · 전망 표현 포함 여부
            List<String> answer        // 응답 (줄 단위, 빈 줄 제외)
    ) {
        static SummaryCase of(String label, String prompt, String answer) {
            List<String> lines = (answer == null ? "" : answer).lines()
                    .map(String::strip)
                    .filter(line -> !line.isEmpty())
                    .toList();
            String text = String.join("\n", lines);
            int bullets = (int) lines.stream().filter(SummaryCase::isBullet).count();
            int maxLen = lines.stream().mapToInt(String::length).max().orElse(0);
            boolean opinion = OPINION_WORDS.stream().anyMatch(text::contains);
            return new SummaryCase(label, prompt.strip().lines().toList(),
                    text.length(), lines.size(), bullets, maxLen, opinion, lines);
        }

        private static boolean isBullet(String line) {
            return line.startsWith("-") || line.startsWith("•") || line.startsWith("*")
                    || line.matches("^\\d+\\..*");
        }
    }

    /** /summary 응답 — before · after 블록과 차이 요약 */
    public record SummaryComparison(
            SummaryCase before,
            SummaryCase after,
            List<String> differences
    ) {
    }

    /** 두 응답의 차이를 사람이 읽을 수 있는 문장으로 정리한다 */
    private static List<String> differences(SummaryCase before, SummaryCase after) {
        return List.of(
                "응답 길이   : before " + before.answerLength() + "자 / after " + after.answerLength() + "자",
                "줄 수       : before " + before.lineCount() + "줄 / after " + after.lineCount() + "줄",
                "불릿 수     : before " + before.bulletCount() + "개 / after " + after.bulletCount() + "개 (요구: 3개)",
                "가장 긴 줄  : before " + before.maxLineLength() + "자 / after " + after.maxLineLength()
                        + "자 (요구: " + MAX_BULLET_LENGTH + "자 이내)",
                "의견·전망   : before " + yesNo(before.containsOpinion()) + " / after " + yesNo(after.containsOpinion())
                        + " (요구: 포함 안 함)"
        );
    }

    private static String yesNo(boolean value) {
        return value ? "포함" : "없음";
    }

    /** 프롬프트의 {article} 자리에 기사를 넣어 호출하고 응답 텍스트만 꺼낸다 */
    private String ask(String promptTemplate, String article) {
        return chatClient.prompt()
                .user(u -> u.text(promptTemplate).param("article", article))
                .call()
                .content();
    }
}
