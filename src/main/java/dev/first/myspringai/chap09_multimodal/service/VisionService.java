package dev.first.myspringai.chap09_multimodal.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.util.MimeType;

import java.util.List;

/**
 * Vision — 이미지를 이해하는 LLM
 * 슬라이드: S09_멀티모달_이미지음성 — S7 Vision
 *
 * 이 섹션에서 실무 가치가 가장 높다.
 * ChatClient 에 media 로 이미지를 첨부하기만 하면 되고,
 * 구조화 응답(.entity())과 결합하면 "이미지 → 객체" 파이프라인이 완성된다.
 * 주의: 이미지 1장 = 텍스트 수천 토큰 수준의 비용 (S7)
 */
@Service
public class VisionService {

    private static final Logger log = LoggerFactory.getLogger(VisionService.class);

    private static final String DESCRIBE_PROMPT = "이 이미지를 한국어로 간결하게 설명해줘.";

    private static final String RECEIPT_SYSTEM_PROMPT = """
            너는 영수증 판독 도우미다.
            이미지에서 상호명, 결제일자(YYYY-MM-DD), 총액(숫자만), 품목 목록을 추출하라.
            이미지에서 읽을 수 없는 항목은 null 로 두고 절대 지어내지 마라.""";
    private static final String RECEIPT_USER_PROMPT = "이 영수증에서 정보를 추출해줘.";

    private final ChatClient chatClient;

    public VisionService(ChatClient.Builder builder) {
        this.chatClient = builder.clone().build();
    }

    /**
     * 이미지를 자연어로 설명한다.
     * @param mimeType 업로드 파일의 실제 형식 (image/png, image/jpeg ...)
     */
    public String describe(Resource image, MimeType mimeType) {
        log.info("[Vision] describe - {} ({})", image.getFilename(), mimeType);
        return chatClient.prompt()
                .user(u -> u.text(DESCRIBE_PROMPT).media(mimeType, image))
                .call()
                .content();
    }

    /**
     * 영수증 이미지에서 정보를 "구조화 객체"로 추출한다. (S7 Vision + 구조화 응답)
     * 이미지에서 바로 Receipt 객체로 매핑된다.
     */
    public Receipt extractReceipt(Resource image, MimeType mimeType) {
        log.info("[Vision] extractReceipt - {} ({})", image.getFilename(), mimeType);
        return chatClient.prompt()
                .system(RECEIPT_SYSTEM_PROMPT)
                .user(u -> u.text(RECEIPT_USER_PROMPT).media(mimeType, image))
                .call()
                .entity(Receipt.class);   // ← 이미지 → 객체
    }

    /** 영수증 구조화 모델 (읽을 수 없는 항목은 null) */
    public record Receipt(
            String storeName,
            String date,
            Integer totalAmount,
            List<String> items
    ) {}
}
