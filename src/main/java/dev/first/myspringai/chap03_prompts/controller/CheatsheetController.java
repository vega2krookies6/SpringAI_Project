package dev.first.myspringai.chap03_prompts.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** S13 기법 선택 치트시트 — LLM을 호출하지 않으므로 Service 없음 */
@RestController
@RequestMapping("/api/s03/technique")
public class CheatsheetController {

    /**
     * 기법 선택 치트시트 — 증상으로 찾아 쓰는 처방전 (S03 슬라이드 13 · docs/chap03_cheatsheet.md와 동일 내용)
     * 테스트: GET http://localhost:8080/api/s03/technique/cheatsheet   (LLM 호출 없음)
     */
    @GetMapping("/cheatsheet")
    public List<Map<String, String>> cheatsheet() {
        return List.of(
                entry("출력이 들쭉날쭉하다", "출력 형식 명시 + Few-shot 예시",
                        "형식은 설명보다 예시가 고정", "/api/s03/technique/shot/compare"),
                entry("답변 관점이 어긋난다", "역할(Persona) 부여",
                        "전문성 수준과 관점 고정", "/api/s03/role/separated"),
                entry("없는 사실을 지어낸다", "제약 명시 (\"모르면 모른다고\")",
                        "환각의 1차 방어선", "/api/s03/system-prompt/out-of-policy"),
                entry("복잡한 판단을 틀린다", "Chain-of-Thought",
                        "단계별 검토 후 결론", "/api/s03/technique/cot/compare"),
                entry("도메인 분류가 부정확하다", "Few-shot 2~5개",
                        "우리 도메인의 정답 예시 제공", "/api/s03/technique/few-shot"),
                entry("프롬프트가 코드에 흩어져 있다", "Template + 외부 파일 분리",
                        "리뷰·버전 관리 대상으로", "/api/s03/template/prompt-file"));
    }

    private Map<String, String> entry(String symptom, String prescription, String why, String tryIt) {
        return Map.of("증상", symptom, "처방", prescription, "이유", why, "실습", tryIt);
    }
}
