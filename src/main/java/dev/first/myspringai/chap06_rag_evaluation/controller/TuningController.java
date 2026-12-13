package dev.first.myspringai.chap06_rag_evaluation.controller;

import dev.first.myspringai.chap06_rag_evaluation.tuning.TuningService;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 슬라이드: S06_RAG품질개선_튜닝과평가 — S6 청킹 · S7 검색 파라미터
 *
 *  POST /api/tuning/ingest-all   청크 크기별(200/500/1000) 적재
 *  GET  /api/tuning/compare      청크 크기별 검색 결과 비교
 *  GET  /api/tuning/search       검색 파라미터 실험 (topK / threshold / filter)
 *
 * 실습 순서: ingest-all(1회) → compare로 크기별 차이 관찰 → search로 threshold 감 잡기
 *           → 정한 값을 application.properties에 반영 → EvalController로 평가
 * compare · search는 검색만 하므로 LLM 답변 비용이 없다 (질문 임베딩만 발생).
 */
@RestController
@RequestMapping("/api/tuning")
public class TuningController {

    private final TuningService tuningService;

    public TuningController(TuningService tuningService) {
        this.tuningService = tuningService;
    }

    /**
     * S6 — 청크 크기별 적재. 다시 호출하면 이 장의 기존 청크를 지우고 새로 적재한다.
     * ⚠️ 문서를 청크 크기 개수(3)만큼 임베딩한다.
     * 테스트: POST http://localhost:8080/api/tuning/ingest-all
     */
    @PostMapping("/ingest-all")
    public Map<String, Object> ingestAll() {
        return tuningService.ingestAll();
    }

    /**
     * S6 — 같은 질문을 청크 크기별로 검색해 나란히 비교
     * 테스트: GET http://localhost:8080/api/tuning/compare?q=근속 5년차 직원의 연차는 며칠이고, 급한 일이 생겨 미리 신청하지 못하면 어떻게 하나요?&topK=1&category=인사규정
     *         GET http://localhost:8080/api/tuning/compare?q=하자보증기간은 언제부터 얼마 동안이고, 그 기간에 발견된 하자는 어떻게 처리하나요?&topK=1&category=계약서
     *         (PDF 계약서 — 조항이 길어 200 크기에서 잘리는 모습이 더 뚜렷하다)
     *
     * 이 질문을 쓰는 이유 — 정답이 제12조 ②(가산 휴가)와 ④ 끝의 "다만 ..."(예외) 두 곳에 흩어져 있다.
     *   chunkSize_200  : 조항이 중간에서 잘려 ②와 ④가 다른 청크로 나뉨 → topK=1로는 한쪽(특히 예외 문장)을 놓침
     *   chunkSize_500  : 제12조 전체가 한 청크에 들어와 두 근거를 모두 담음
     *   chunkSize_1000 : 제12조는 담지만 제5조 · 제13조 등 무관한 조항까지 섞여 노이즈 ↑ (chars 값 비교)
     * topK=1로 두면 "1등 청크 하나에 정답이 다 들어 있는가"가 분명히 드러난다.
     * (실제 분할 위치는 토크나이저에 따라 다를 수 있으니 결과의 text를 직접 확인)
     *
     * [결론] "작게 자르면 놓치고, 크게 자르면 섞인다. 문서 구조에 맞춰 고르고, 평가로 확인한다."
     *   1) 작은 청크 — score는 높지만 조항이 쪼개져 예외 · 조건 문장을 놓침 → 반쪽짜리 답변 위험
     *   2) 큰 청크   — 문맥은 온전하지만 무관한 조항이 섞여 토큰 비용 ↑ · 엉뚱한 답변 여지 ↑
     *   3) 중간 청크 — 이 문서에선 "조항 1~2개 = 청크 1개"가 되어 균형점 (모든 문서의 정답은 아님)
     *   4) score만 믿지 말고 text에 정답 문장이 있는지 눈으로 확인한다
     *   5) 청크 크기는 문서의 의미 단위(조항 · 절)에 맞춘다 — 규정과 계약서는 적정 크기가 다를 수 있다
     *   6) compare는 "감 잡기" 단계 → active-chunk-size 변경 후 /api/eval/run 점수로 최종 확인
     */
    @GetMapping("/compare")
    public Map<String, Object> compare(@RequestParam String q,
                                       @RequestParam(defaultValue = "2") int topK,
                                       @RequestParam(required = false) String category) {
        return tuningService.compare(q, topK, category);
    }

    /**
     * S7 — 검색 파라미터(topK · threshold · 필터) 실험
     * [A]~[C]는 chunkSize=500 · category=인사규정을 고정한다.
     *   chunkSize 생략 → 200/500/1000 청크가 섞여 같은 내용이 중복으로 나옴
     *   category 생략  → 계약서 PDF 청크까지 섞여 아래 실측 score · hitCount가 달라짐 ([D]에서 따로 비교)
     *
     * [A] topK — 몇 개를 가져오나 (threshold=0.0 고정)
     *  ① http://localhost:8080/api/tuning/search?q=병가를 쓰면 월급은 얼마나 나오나요?&chunkSize=500&category=인사규정&topK=1&threshold=0.0
     *  ② http://localhost:8080/api/tuning/search?q=병가를 쓰면 월급은 얼마나 나오나요?&chunkSize=500&category=인사규정&topK=5&threshold=0.0
     *     → ①은 병가(제14조)가 든 청크 1개 (score ≈ 0.38)
     *       ②는 score 0.38 / 0.30 / 0.16 / 0.16 순 — 아래 두 개는 무관한 조항(노이즈)
     *       (chunkSize=500 청크가 문서 전체에 4개뿐이라 topK=5여도 4개)
     *       topK를 늘리면 근거는 많아지지만 노이즈와 토큰도 함께 늘어난다
     *
     * [B] threshold — 몇 점 미만을 버리나 (topK=5 고정, ②와 비교)
     *  ③ http://localhost:8080/api/tuning/search?q=병가를 쓰면 월급은 얼마나 나오나요?&chunkSize=500&category=인사규정&topK=5&threshold=0.25
     *  ④ http://localhost:8080/api/tuning/search?q=병가를 쓰면 월급은 얼마나 나오나요?&chunkSize=500&category=인사규정&topK=5&threshold=0.4
     *     → ③ 0.16짜리 노이즈 2개가 빠지고 hitCount = 2, 정답 청크는 유지 (적당한 기준선)
     *       ④ 정답 청크(0.38)까지 버려져 hitCount = 0 → "검색 실패" (너무 높은 기준선)
     *
     * [C] 함정 질문 — 문서에 없는 내용 (threshold 효과가 가장 잘 보임)
     *  ⑤ http://localhost:8080/api/tuning/search?q=구내식당 점심 메뉴는 어떻게 되나요?&chunkSize=500&category=인사규정&topK=3&threshold=0.0
     *  ⑥ http://localhost:8080/api/tuning/search?q=구내식당 점심 메뉴는 어떻게 되나요?&chunkSize=500&category=인사규정&topK=3&threshold=0.25
     *     → ⑤ 관련 없어도 3개(score 0.16 / 0.13 / 0.13)를 억지로 가져옴 (LLM에 넘기면 환각 재료)
     *       ⑥ 모두 기준선 미만이라 hitCount = 0 → "확인할 수 없습니다"로 이어짐
     *
     * [D] 메타데이터 필터 — 문서 2개(인사규정 · 계약서)가 섞인 상태에서 범위 좁히기
     *  ⑦ http://localhost:8080/api/tuning/search?q=검수 결과는 며칠 이내에 통보해야 하나요?&chunkSize=500&topK=4
     *  ⑧ http://localhost:8080/api/tuning/search?q=검수 결과는 며칠 이내에 통보해야 하나요?&chunkSize=500&topK=4&category=계약서
     *     → ⑦ hits의 category에 인사규정 · 계약서가 섞여 나옴 (질문과 무관한 문서가 근거 후보에 끼어듦)
     *       ⑧ 계약서 청크만 남음 — 문서 종류를 알면 필터로 노이즈를 원천 차단할 수 있다
     *
     * ※ [A]~[C] score는 PDF 추가 전, 인사규정 문서만으로 잰 값이다.
     *
     * ※ score는 text-embedding-3-small · chunkSize=500 실측값. 0.5처럼 "흔히 쓰는 값"은 이 데이터에선 너무 높다.
     *   "정답 청크 점수(0.38) > 기준선(0.25) > 함정 질문 최고 점수(0.16)"가 되도록 정한 것 (= 캘리브레이션)
     *   모델 · 문서 · 청크 크기를 바꾸면 ②와 ⑤를 다시 실행해 기준선을 재조정한다.
     */
    @GetMapping("/search")
    public Map<String, Object> search(@RequestParam String q,
                                      @RequestParam(defaultValue = "4") int topK,
                                      @RequestParam(defaultValue = "0.0") double threshold,
                                      @RequestParam(required = false) Integer chunkSize,
                                      @RequestParam(required = false) String category) {
        return tuningService.search(q, topK, threshold, chunkSize, category);
    }
}
