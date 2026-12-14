package dev.first.myspringai.chap09_multimodal.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.util.MimeType;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Vision — 이미지를 이해하는 LLM
 * 슬라이드: S09_멀티모달_이미지음성 — S7 Vision
 *
 * 이 섹션에서 실무 가치가 가장 높다.
 * ChatClient 에 media 로 이미지를 첨부하기만 하면 되고,
 * 구조화 응답(.entity())과 결합하면 "이미지 → 객체" 파이프라인이 완성된다.
 * 주의: 이미지 1장 = 텍스트 수천 토큰 수준의 비용 (S7)
 *
 * ── 영수증 판독을 안정시키는 3단계 (특정 영수증에 맞춘 프롬프트 수정은 하지 않는다) ──
 *   ① 타입 설계   : 품목을 List<String> 이 아닌 Item(name · quantity · unitPrice · amount) 으로 받는다
 *                   → 한 줄의 정보를 필드로 나눠 담으므로 "어느 열이 품목명인가"를 모델이 임의로 고르지 않는다
 *   ② 일반 규칙   : 어떤 가게 영수증에도 통하는 규칙만 프롬프트에 둔다
 *   ③ 코드 검증   : 영수증에 인쇄된 합계 − 할인 = 결제금액 인지 대조 (chap07 근거 검증과 같은 원리 — LLM 출력을 믿지 않는다)
 *                   품목 금액 합 ≠ 인쇄된 합계는 영수증 형식에 따라 정상일 수 있으므로 "참고(notes)"로만 알린다
 */
@Service
public class VisionService {

    private static final Logger log = LoggerFactory.getLogger(VisionService.class);

    private static final String DESCRIBE_PROMPT = "이 이미지를 한국어로 간결하게 설명해줘.";

    /** ② 일반 규칙만 둔다 — 특정 가게 · 특정 코드에 대한 예외 지시는 넣지 않는다 */
    private static final String RECEIPT_SYSTEM_PROMPT = """
            너는 영수증 판독 도우미다.
            이미지에서 상호명, 결제일자(YYYY-MM-DD), 품목 목록, 합계, 할인 금액, 최종 결제금액을 추출하라.
            - 품목 name에는 상품을 설명하는 텍스트만 넣어라. 바코드, 상품 코드, 프로모션 코드처럼 상품명이 아닌 값은 넣지 마라.
            - 한 품목 줄의 수량 · 단가 · 금액은 quantity, unitPrice, amount에 숫자로 넣어라.
            - subtotalAmount는 영수증에 인쇄된 합계(할인 전 금액)다. 직접 계산하지 말고 인쇄된 값을 읽어라.
            - discountAmount는 할인 · 쿠폰으로 빠진 금액의 합계다. 없으면 0이다.
            - totalAmount는 할인이 적용된 뒤 실제로 결제한 금액이다.
            - 읽을 수 없는 값은 null로 두고 절대 지어내지 마라. 같은 품목을 반복해서 만들지 마라.""";
    /**
     * 품목 금액 합과 인쇄된 합계의 허용 차이 비율.
     * 영수증 형식(봉투값 · 세금 표기 등)에 따라 조금은 다를 수 있으므로 이 비율 이내면 "참고",
     * 넘으면 판독 오류로 보고 "경고"로 올린다. (예: 0.5 = 50% 이상 차이)
     * TODO: 실제 영수증 데이터로 적정 값을 다시 정한다 (현재 샘플은 가상 이미지라 금액이 맞지 않음)
     */
    private static final double ITEM_SUM_TOLERANCE = 0.5;

    private static final String RECEIPT_USER_PROMPT = "이 영수증에서 정보를 추출해줘.";

    private final ChatClient chatClient;

    public VisionService(ChatClient.Builder builder) {
        // Vision 전용 모델이 따로 없다 — 채팅 모델(gpt-4o-mini)이 이미지도 이해한다
        this.chatClient = builder.clone().build();
    }

    /**
     * 이미지를 자연어로 설명한다.
     * @param mimeType 업로드 파일의 실제 형식 (image/png, image/jpeg ...)
     */
    public String describe(Resource image, MimeType mimeType) {
        log.info("[Vision] describe - {} ({})", image.getFilename(), mimeType);
        return chatClient.prompt()
                // 텍스트 질문 + 이미지 첨부를 하나의 user 메시지로 — media(형식, 파일)
                // 형식(mimeType)은 업로드 파일의 실제 Content-Type 을 그대로 넘긴다 (png를 jpeg로 속이면 오류)
                .user(u -> u.text(DESCRIBE_PROMPT).media(mimeType, image))
                .call()
                .content();   // 자연어 설명
    }

    /**
     * 영수증 이미지에서 정보를 "구조화 객체"로 추출하고, 금액이 맞는지 코드로 검증한다. (S7 Vision + 구조화 응답)
     * @return 판독 결과(Receipt) + 검증 결과(verified · warnings)
     */
    public ReceiptResult extractReceipt(Resource image, MimeType mimeType) {
        log.info("[Vision] extractReceipt - {} ({})", image.getFilename(), mimeType);
        Receipt receipt = chatClient.prompt()
                .system(RECEIPT_SYSTEM_PROMPT)                                   // 일반 규칙 + "지어내지 마라"
                .user(u -> u.text(RECEIPT_USER_PROMPT).media(mimeType, image))  // 질문 + 영수증 이미지
                .call()
                // Receipt 필드에 맞는 JSON 형식 지시가 프롬프트에 자동 추가되고, 응답 JSON → Receipt로 변환
                .entity(Receipt.class);   // ← 이미지 → 객체 (chap02 구조화 응답과 같은 기능)
        return verify(receipt);           // ③ 코드 검증
    }

    /**
     * OCR 방식 — 이미지는 Upstage OCR 이 "읽고", LLM 은 읽힌 텍스트를 "구조화"만 한다.
     * 같은 Receipt 구조 · 같은 일반 규칙 프롬프트 · 같은 검증을 사용해 Vision 방식과 공정하게 비교한다.
     * 이미지가 필요 없으므로 텍스트 전용 모델(예: Solar Pro 4)로도 동작한다.
     * @param ocrText UpstageOcrService.readText() 결과
     */
    public ReceiptResult extractReceiptFromText(String ocrText) {
        log.info("[Vision] extractReceiptFromText - OCR {}자", ocrText.length());
        Receipt receipt = chatClient.prompt()
                .system(RECEIPT_SYSTEM_PROMPT)
                .user(u -> u.text("아래는 영수증 이미지를 OCR로 읽은 텍스트다. 이 텍스트에서 정보를 추출해줘.\n\n[OCR 텍스트]\n{ocr}")
                        .param("ocr", ocrText))
                .call()
                .entity(Receipt.class);
        return verify(receipt);
    }

    /**
     * ③ 금액 검증
     *   - 기본 검증 (verified 판정): 인쇄된 합계 − 할인 = 결제금액
     *       → 영수증에 인쇄된 숫자끼리의 관계라 가게 · 형식과 무관하게 성립해야 한다. 어긋나면 판독 오류 가능성
     *   - 품목 금액 합 vs 인쇄된 합계 (ITEM_SUM_TOLERANCE 기준)
     *       → 조금 다르면 "참고(notes)" – 봉투값 · 세금 표기 등 영수증 형식 차이일 수 있음
     *       → 크게 다르면 "경고(warnings)" – 합계와 결제금액을 둘 다 똑같이 잘못 읽은 경우는
     *         기본 검증으로 잡히지 않으므로, 품목 합과의 큰 차이로 판독 오류를 잡는다
     */
    private ReceiptResult verify(Receipt r) {
        List<String> warnings = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        if (r == null) {
            return new ReceiptResult(null, 0, false, List.of("판독 결과가 비어 있습니다"), List.of());
        }
        if (r.items() == null || r.items().isEmpty()) {
            warnings.add("품목을 읽지 못했습니다");
        }

        // 품목 금액 합 (읽지 못한 amount 는 제외하고 참고로 알림)
        int itemSum = 0;
        if (r.items() != null) {
            itemSum = r.items().stream().map(Receipt.Item::amount).filter(Objects::nonNull).mapToInt(Integer::intValue).sum();
            long missingAmount = r.items().stream().filter(i -> i.amount() == null).count();
            if (missingAmount > 0) {
                notes.add("금액을 읽지 못한 품목이 %d개 있습니다".formatted(missingAmount));
            }
        }

        int discount = r.discountAmount() == null ? 0 : r.discountAmount();
        if (r.totalAmount() == null) {
            warnings.add("결제금액을 읽지 못했습니다");
        } else if (r.subtotalAmount() == null) {
            warnings.add("인쇄된 합계를 읽지 못해 금액을 검증할 수 없습니다");
        } else if (r.subtotalAmount() - discount != r.totalAmount()) {
            // 기본 검증 실패 — 인쇄된 숫자끼리 맞지 않으면 판독 오류 가능성이 높다
            warnings.add("합계(%d) − 할인(%d) = %d 이 결제금액(%d)과 다릅니다 — 판독 오류 가능성"
                    .formatted(r.subtotalAmount(), discount, r.subtotalAmount() - discount, r.totalAmount()));
        }

        if (r.subtotalAmount() != null && r.subtotalAmount() > 0 && itemSum != r.subtotalAmount()) {
            double gap = Math.abs(itemSum - r.subtotalAmount()) / (double) r.subtotalAmount();
            String msg = "품목 금액 합(%d)과 인쇄된 합계(%d)가 %.0f%% 다릅니다"
                    .formatted(itemSum, r.subtotalAmount(), gap * 100);
            if (gap >= ITEM_SUM_TOLERANCE) {
                warnings.add(msg + " — 판독 오류 가능성");               // 크게 다름 → 판정에 반영
            } else {
                notes.add(msg + " — 누락 품목 또는 영수증 형식 차이 확인");  // 조금 다름 → 참고
            }
        }

        boolean verified = warnings.isEmpty();
        log.info("[Vision] receipt verified={} warnings={} notes={}", verified, warnings, notes);
        return new ReceiptResult(r, itemSum, verified, warnings, notes);
    }

    /** ① 영수증 구조화 모델 (읽을 수 없는 항목은 null) */
    public record Receipt(
            String storeName,        // 상호명 (지점명이 있으면 함께)
            String date,             // 결제일자 YYYY-MM-DD
            List<Item> items,        // 품목 목록 — 한 줄을 필드로 나눠 받는다
            Integer subtotalAmount,  // 영수증에 인쇄된 합계 (할인 전)
            Integer discountAmount,  // 할인 · 쿠폰 합계 (없으면 0)
            Integer totalAmount      // 최종 결제금액 — Integer라서 못 읽으면 null 가능 (int면 0이 되어 오해 소지)
    ) {
        /** 품목 한 줄: 이름 · 수량 · 단가 · 금액 */
        public record Item(String name, Integer quantity, Integer unitPrice, Integer amount) {}
    }

    /** 판독 결과 + 검증 결과 (API 응답) */
    public record ReceiptResult(
            Receipt receipt,         // 모델이 읽은 값
            int itemSum,             // 품목 금액 합 (코드 계산)
            boolean verified,        // 기본 검증(합계 − 할인 = 결제금액) 통과 여부
            List<String> warnings,   // 검증 경고 (verified=false 사유)
            List<String> notes       // 참고 사항 (판정에 영향 없음)
    ) {}
}
