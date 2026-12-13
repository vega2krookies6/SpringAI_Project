package dev.first.myspringai.chap09_multimodal.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.image.Image;
import org.springframework.ai.image.ImagePrompt;
import org.springframework.ai.image.ImageModel;
import org.springframework.ai.image.ImageResponse;
import org.springframework.ai.openai.OpenAiImageOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Base64;
import java.util.UUID;

/**
 * 이미지 생성 — ImageModel
 * 슬라이드: S09_멀티모달_이미지음성 — S4 통일된 추상화 · S6 이미지 생성
 *
 * ChatModel 과 같은 패턴: 주입받아서 call().
 * 모델은 application.properties 의 spring.ai.openai.image.model 을 따른다.
 *
 * 응답 형식은 모델마다 다르다.
 *  - gpt-image 계열   : base64 만 반환 → uploads/ 에 저장하고 /images/파일명 으로 제공 (UploadResourceConfig)
 *  - dall-e-3        : 임시 URL 반환 → 만료되므로 실무에서는 즉시 스토리지에 저장해야 한다 (S6 실무 체크)
 */
@Service
public class ImageGenService {

    private static final Logger log = LoggerFactory.getLogger(ImageGenService.class);

    /** 생성 이미지 저장 폴더 (프로젝트 루트 기준, .gitignore 대상) */
    public static final String UPLOAD_DIR = "uploads";
    /** 저장 이미지를 브라우저에 제공하는 URL 경로 */
    public static final String IMAGE_URL_PREFIX = "/images/";

    private static final String DEFAULT_MODEL = "gpt-image-2.5-flare";
    private static final String DEFAULT_QUALITY = "low";
    private static final String IMAGE_SIZE = "1024x1024";
    private static final String FILE_EXTENSION = ".png";

    private final ImageModel imageModel;
    private final String modelName;
    private final String quality;

    /**
     * @param modelName application.properties 의 spring.ai.openai.image.model
     *                  ※ 호출 옵션에 모델을 직접 넣어야 한다. OpenAiImageOptions.builder() 는 모델을 비워 두면
     *                    기본값(gpt-image-1-mini)을 채우고, 이 값이 설정 파일 값을 덮어쓴다. (Spring AI 2.0.3)
     * @param quality   application.properties 의 spring.ai.openai.image.quality (low | medium | high)
     *                  지정하지 않으면 auto 로 생성되어 비용이 커질 수 있다.
     */
    public ImageGenService(ImageModel imageModel,
                           @Value("${spring.ai.openai.image.model:" + DEFAULT_MODEL + "}") String modelName,
                           @Value("${spring.ai.openai.image.quality:" + DEFAULT_QUALITY + "}") String quality) {
        this.imageModel = imageModel;
        this.modelName = modelName;
        this.quality = quality;
    }

    /**
     * 프롬프트로 이미지를 생성한다.
     * base64 응답이면 파일로 저장하고 로컬 URL 을, URL 응답이면 원격 URL 을 돌려준다.
     */
    public GeneratedImage generate(String prompt) {
        log.info("[Image] generate - model={}, quality={}, prompt='{}'", modelName, quality, prompt);

        // ① 프롬프트 + 옵션을 ImagePrompt로 묶어 호출 — ChatModel.call(Prompt)과 같은 모양 (S4)
        ImageResponse res = imageModel.call(new ImagePrompt(prompt,
                OpenAiImageOptions.builder()
                        .model(modelName)      // 설정 파일의 모델 (직접 넣지 않으면 기본값이 덮어씀)
                        .quality(quality)      // low | medium | high — 품질이 높을수록 비용 ↑
                        .size(IMAGE_SIZE)      // 1024x1024
                        .build()));

        // ② 응답이 비었으면 실패 — 모델 접근 권한이 없거나 요청 값이 잘못된 경우
        if (res == null || res.getResult() == null || res.getResult().getOutput() == null) {
            throw new IllegalStateException("이미지 생성 응답이 비어 있습니다. 이미지 모델 접근 권한과 요청 값을 확인하세요.");
        }

        // ③ 결과 이미지 — 모델에 따라 URL 또는 base64 중 하나만 들어 있다
        Image output = res.getResult().getOutput();
        String remoteUrl = output.getUrl();      // dall-e 계열: 임시 URL
        String base64 = output.getB64Json();     // gpt-image 계열: base64 문자열

        // ④-a URL 응답 → 그대로 반환 (만료되므로 savedLocally=false로 표시)
        if (remoteUrl != null && !remoteUrl.isBlank()) {
            log.info("[Image] 생성 완료 (원격 URL): {}", remoteUrl);
            return new GeneratedImage(remoteUrl, false);
        }
        // ④-b 둘 다 없으면 실패
        if (base64 == null || base64.isBlank()) {
            throw new IllegalStateException("이미지 생성 응답에 URL 과 base64 데이터가 모두 없습니다.");
        }
        // ④-c base64 응답 → 파일로 저장하고 로컬 URL 반환
        return new GeneratedImage(saveBase64(base64), true);
    }

    /** base64 이미지를 uploads/ 에 저장하고 브라우저에서 열 수 있는 URL 경로를 반환한다. */
    private String saveBase64(String base64) {
        try {
            Path uploadDir = Paths.get(UPLOAD_DIR);   // 프로젝트 루트(실행 위치) 기준 uploads/
            Files.createDirectories(uploadDir);       // 폴더가 없으면 생성 (있으면 그대로)

            String fileName = UUID.randomUUID() + FILE_EXTENSION;   // 겹치지 않는 파일명 (예: 5d3f...png)
            Path target = uploadDir.resolve(fileName);              // uploads/5d3f...png
            Files.write(target, Base64.getDecoder().decode(base64)); // base64 문자열 → 바이트 → 파일

            log.info("[Image] 생성 완료 (base64 → 파일 저장): {}", target.toAbsolutePath());
            // 브라우저용 경로 반환 — UploadResourceConfig가 /images/** 를 uploads/ 로 연결해 준다
            return IMAGE_URL_PREFIX + fileName;
        } catch (IOException e) {
            throw new IllegalStateException("생성된 이미지를 파일로 저장하지 못했습니다.", e);
        }
    }

    /**
     * 이미지 생성 결과
     * @param url          브라우저에서 열 수 있는 주소 (로컬 /images/... 또는 원격 URL)
     * @param savedLocally true 면 uploads/ 에 저장됨, false 면 만료되는 원격 URL
     */
    public record GeneratedImage(String url, boolean savedLocally) {}
}
