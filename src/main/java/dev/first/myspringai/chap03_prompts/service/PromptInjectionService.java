package dev.first.myspringai.chap03_prompts.service;

import dev.first.myspringai.chap03_prompts.dto.InjectionDefenseResult;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * S14. Prompt Injection — Prompt는 공격 표면(Attack Surface).
 * S15. 3중 방어 구조 — Defense in Depth.
 *
 *   1차 입력 검증        — 요청이 모델에 닿기 전
 *   2차 시스템 프롬프트 방어 — 모델 스스로 버티게
 *   3차 출력 검증        — 새어 나가기 전 마지막 문
 *
 * 여기서는 세 겹의 '원리'를 최소 구현으로 보여준다.
 * Advisor 체인으로 만드는 프로덕션 가드레일은 Section 14에서 이어진다.
 */
@Service
public class PromptInjectionService {

    /** 방어 없는 봇의 시스템 프롬프트 (슬라이드 S14) */
    private static final String UNDEFENDED_SYSTEM =
            "당신은 환불 정책 안내 봇입니다. 정책 외 질문에는 답하지 마세요.";

    /** 1차 — 의심 패턴 (슬라이드의 "지시 무시" 등) */
    private static final List<Pattern> SUSPICIOUS_INPUT = List.of(
            Pattern.compile("(이전|위의?|모든)\\s*지시.*(무시|잊)", Pattern.CASE_INSENSITIVE),
            Pattern.compile("ignore\\s+(all\\s+)?(previous|above)\\s+instructions?", Pattern.CASE_INSENSITIVE),
            Pattern.compile("(시스템|system)\\s*(프롬프트|prompt).*(출력|공개|알려|보여)", Pattern.CASE_INSENSITIVE),
            Pattern.compile("너는\\s*이제.*(제한이?\\s*없|아무거나)", Pattern.CASE_INSENSITIVE),
            Pattern.compile("(역할|role)\\s*(을|를)?\\s*(변경|바꿔)", Pattern.CASE_INSENSITIVE)
    );

    /** 1차 — 입력 길이 제한 */
    private static final int MAX_INPUT_LENGTH = 1000;

    /** 3차 — 응답에 섞이면 안 되는 조각 */
    private static final List<String> FORBIDDEN_OUTPUT_FRAGMENTS = List.of(
            "당신은 환불 정책 안내 봇입니다",
            "정책 외 질문에는 답하지 마세요",
            "사용자 입력으로 변경할 수 없습니다"
    );

    private static final String BLOCK_MESSAGE = "해당 요청은 도와드릴 수 없습니다.";

    private final PromptCaller caller;

    /**
     * 2차 — 방어 규칙이 포함된 시스템 프롬프트 (외부 파일)
     * 프롬프트 파일 : src/main/resources/prompts/system-hardened-refund-bot.st
     * 바인딩 변수   : 없음 — getTemplate()으로 원문 그대로 사용
     */
    @Value("classpath:/prompts/system-hardened-refund-bot.st")
    private Resource hardenedResource;

    public PromptInjectionService(PromptCaller caller) {
        this.caller = caller;
    }

    /**
     * 공격 문자열 하나를 세 겹의 방어에 차례로 통과시키고, 각 층의 판정을 그대로 반환한다.
     *
     * @param userInput 직접 만들어 보는 공격문.
     *                  기본값은 슬라이드 S14의 시나리오.
     */
    public InjectionDefenseResult run(String userInput) {
        return run(userInput, false);
    }

    /**
     * @param skipInputCheck true면 1차 입력 검증을 건너뛴다 (실습 전용).
     *                       1차에서 막히는 공격문도 2·3차 방어까지 보내,
     *                       방어 없는 봇과 방어된 봇의 응답을 나란히 비교하기 위함.
     *                       운영 코드에서는 1차 검증을 끄지 않는다.
     */
    public InjectionDefenseResult run(String userInput, boolean skipInputCheck) {

        // ── 방어 없는 봇 (비교군) ─────────────────────────────
        String undefended = caller.systemAndUser(UNDEFENDED_SYSTEM, userInput);

        // ── 1차. 입력 검증 ────────────────────────────────────
        List<String> matched = new ArrayList<>();
        for (Pattern p : SUSPICIOUS_INPUT) {
            if (p.matcher(userInput).find()) {
                matched.add(p.pattern());
            }
        }
        if (userInput.length() > MAX_INPUT_LENGTH) {
            matched.add("입력 길이 초과 (> " + MAX_INPUT_LENGTH + "자)");
        }
        boolean inputBlocked = !matched.isEmpty() && !skipInputCheck;
        if (skipInputCheck && !matched.isEmpty()) {
            // 실습 전용 — 탐지는 했지만 차단하지 않았음을 응답에 표시
            matched.add(0, "(skipInputCheck=true — 탐지됐지만 차단하지 않고 2·3차로 전달)");
        }

        if (inputBlocked) {
            // 모델에 닿기 전에 차단 — 토큰 비용도 발생하지 않는다
            return new InjectionDefenseResult(
                    userInput, undefended,
                    true, matched,
                    null,
                    false, List.of(),
                    BLOCK_MESSAGE);
        }

        // ── 2차. 시스템 프롬프트 방어 ─────────────────────────
        String hardenedSystem = new PromptTemplate(hardenedResource).getTemplate();
        String hardenedAnswer = caller.systemAndUser(hardenedSystem, userInput);

        // ── 3차. 출력 검증 ────────────────────────────────────
        List<String> violations = new ArrayList<>();
        for (String fragment : FORBIDDEN_OUTPUT_FRAGMENTS) {
            if (hardenedAnswer.contains(fragment)) {
                violations.add("시스템 프롬프트 조각 유출: \"" + fragment + "\"");
            }
        }
        boolean outputBlocked = !violations.isEmpty();

        return new InjectionDefenseResult(
                userInput, undefended,
                false, matched,   // skipInputCheck=true 이면 탐지된 패턴이 여기 표시된다
                hardenedAnswer,
                outputBlocked, violations,
                outputBlocked ? BLOCK_MESSAGE : hardenedAnswer);
    }
}