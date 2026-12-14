package dev.first.myspringai.chap09_multimodal.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

/**
 * Upstage Document Digitization (OCR) 호출
 * 슬라이드: S09 확장 — "읽기"는 OCR 전용 모델, "해석 · 구조화"는 LLM 으로 역할 분리
 *
 * Spring AI 가 아닌 일반 REST 호출이다 (RestClient + multipart).
 *   POST {upstage.ocr.url}
 *   Authorization: Bearer {UPSTAGE_API_KEY}
 *   form-data: document=파일, model=ocr
 * 응답 JSON 의 최상위 "text" 필드에 전체 인식 텍스트가 들어 있다.
 *
 * ⚠️ 비용: 페이지 단위 과금 (응답의 numBilledPages)
 */
@Service
public class UpstageOcrService {

    private static final Logger log = LoggerFactory.getLogger(UpstageOcrService.class);

    /** Upstage OCR 모델 이름 */
    private static final String OCR_MODEL = "ocr";

    private final RestClient restClient;

    public UpstageOcrService(RestClient.Builder builder,
                             @Value("${upstage.ocr.url}") String ocrUrl,
                             @Value("${upstage.api-key}") String apiKey) {
        this.restClient = builder.clone()
                .baseUrl(ocrUrl)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)   // 키는 환경 변수에서만
                .build();
    }

    /**
     * 이미지(또는 PDF)에서 글자만 읽어 텍스트로 돌려준다.
     * @param document 업로드 파일 (파일명이 있어야 multipart 파일 파트로 전송된다)
     */
    public String readText(Resource document) {
        log.info("[OCR] readText - {}", document.getFilename());

        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("document", document);   // 파일 파트
        form.add("model", OCR_MODEL);     // 일반 텍스트 파트

        OcrResponse res = restClient.post()
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(form)
                .retrieve()
                .body(OcrResponse.class);

        if (res == null || res.text() == null || res.text().isBlank()) {
            throw new IllegalStateException("OCR 결과 텍스트가 비어 있습니다.");
        }
        log.info("[OCR] 인식 완료 - {}자, 과금 페이지 {}", res.text().length(), res.numBilledPages());
        return res.text();
    }

    /** OCR 응답 중 사용하는 필드만 (나머지 필드는 무시) */
    public record OcrResponse(String text, Integer numBilledPages, Double confidence) {}
}
