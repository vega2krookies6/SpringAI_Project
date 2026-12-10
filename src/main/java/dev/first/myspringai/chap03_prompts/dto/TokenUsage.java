package dev.first.myspringai.chap03_prompts.dto;

/**
 * 한 번의 LLM 호출에서 사용한 토큰 수.
 * 입력(prompt)과 출력(completion)을 나눠 보여 주어, 합계가 비슷해도 구성이 다를 수 있음을 확인한다.
 * (예: Few-shot은 예시 때문에 입력이 늘지만, 출력이 짧아져 합계가 비슷해짐)
 * 일반적으로 출력 토큰 단가가 입력보다 비싸므로 비용 비교 시 둘을 따로 봐야 한다.
 */
public record TokenUsage(
        Integer prompt,       // 입력 토큰 (system + user 프롬프트)
        Integer completion,   // 출력 토큰 (모델의 답변)
        Integer total         // 합계
) {
}
