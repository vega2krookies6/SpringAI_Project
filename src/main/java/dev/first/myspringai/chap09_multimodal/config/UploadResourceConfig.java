package dev.first.myspringai.chap09_multimodal.config;

import dev.first.myspringai.chap09_multimodal.service.ImageGenService;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Paths;

/**
 * 생성 이미지 제공 설정
 * 슬라이드: S09_멀티모달_이미지음성 — S6 이미지 생성 (결과 저장)
 *
 * /images/** 요청을 프로젝트 루트의 uploads/ 폴더 파일로 연결한다.
 * 예: http://localhost:8080/images/5d3f47e8-....png
 *
 * TODO: 실습용 로컬 저장이다. 실무에서는 S3 같은 오브젝트 스토리지에 저장하고 접근 권한을 둔다.
 */
@Configuration
public class UploadResourceConfig implements WebMvcConfigurer {

    /** 정적 리소스 매핑 등록 — 컨트롤러 없이 파일을 그대로 내려준다 */
    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        // uploads → C:/.../MySpringAIProject/uploads → "file:/C:/.../uploads/" 형태의 URI 문자열
        // 절대 경로 URI 로 변환 (끝의 '/' 가 있어야 폴더로 인식된다)
        String location = Paths.get(ImageGenService.UPLOAD_DIR).toAbsolutePath().toUri().toString();
        registry.addResourceHandler(ImageGenService.IMAGE_URL_PREFIX + "**")              // 이 URL 패턴 요청을 (/images/**)
                .addResourceLocations(location.endsWith("/") ? location : location + "/"); // 이 폴더에서 찾는다 (uploads/)
    }
}
